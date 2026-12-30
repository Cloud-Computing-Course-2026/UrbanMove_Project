package com.urbanmove.fleet.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Receipt and optional pilot projection share a transaction across replicas. */
public final class PilotInbox {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final Counter duplicates;
    private final JsonSchema contract = schema();

    private final JsonSchema purchases = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7)
            .getSchema(PilotInbox.class.getResourceAsStream("/static/purchase.v2.schema.json"));
    private final JsonSchema handoffs = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7)
            .getSchema(PilotInbox.class.getResourceAsStream("/contracts/handoff.v1.schema.json"));

    public static JsonSchema schema() {
        return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7)
                .getSchema(PilotInbox.class.getResourceAsStream("/static/vehicle.v1.schema.json"));
    }

    public PilotInbox(JdbcTemplate db, TransactionTemplate tx, MeterRegistry meters) {
        this.db = db;
        this.tx = tx;
        duplicates = meters.counter("fleet.pilot.duplicates");
    }

    public boolean accept(JsonNode event, Runnable onFirstDelivery) {
        if (event == null) return false;
        boolean handoff = JdbcHandoffEvents.TYPE.equals(event.path("type").asText());
        boolean purchased = "urbanmove.fleet.VehiclePurchased.v2".equals(event.path("type").asText());
        if (purchased && (!event.at("/data/batchId").equals(event.at("/data/operationId"))
                || !event.at("/data/batchId").equals(event.path("correlationid")))) return false;
        if (handoff) {
            if (!handoffs.validate(event).isEmpty()
                    || !event.path("subject").equals(event.at("/data/operationId"))
                    || !event.path("correlationid").equals(event.at("/data/handoffId"))) return false;
        } else if (!(purchased ? purchases : contract).validate(event).isEmpty()
                || !event.path("subject").equals(event.at("/data/vehicleId"))) return false;
        UUID id;
        try {
            id = UUID.fromString(event.get("id").asText());
        } catch (IllegalArgumentException invalid) {
            return false;
        }
        tx.executeWithoutResult(ignored -> {
            int inserted = db.update("INSERT INTO fleet_pilot_inbox(source,id) VALUES (?,?) ON CONFLICT DO NOTHING",
                    event.get("source").asText(), id);
            if (inserted == 1) {
                // The wildcard queue observes handoffs, but its projection only tracks vehicle versions.
                if (!handoff) onFirstDelivery.run();
                return;
            }
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { duplicates.increment(); }
            });
        });
        return true;
    }
}
