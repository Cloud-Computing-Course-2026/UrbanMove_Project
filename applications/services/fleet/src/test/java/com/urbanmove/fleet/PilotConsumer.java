package com.urbanmove.fleet;

import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Test subscriber. Its only source of authoritative snapshots is the owner's HTTP API. */
final class PilotConsumer {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final Function<UUID, JsonNode> snapshot;
    private final JsonSchema contract = schema();

    static JsonSchema schema() {
        return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7)
                .getSchema(PilotConsumer.class.getResourceAsStream("/static/vehicle.v1.schema.json"));
    }

    PilotConsumer(JdbcTemplate db, TransactionTemplate tx, Function<UUID, JsonNode> snapshot) {
        this.db = db;
        this.tx = tx;
        this.snapshot = snapshot;
        db.execute("CREATE TABLE IF NOT EXISTS pilot_inbox (source text, id uuid, PRIMARY KEY(source,id))");
        db.execute("CREATE TABLE IF NOT EXISTS pilot_projection (id uuid PRIMARY KEY, version bigint, status text)");
        db.execute("TRUNCATE pilot_inbox, pilot_projection");
    }

    boolean accept(JsonNode event) {
        if (!contract.validate(event).isEmpty()
                || !event.path("subject").equals(event.at("/data/vehicleId"))) return false;
        UUID vehicle = UUID.fromString(event.get("subject").asText());
        var data = event.get("data");
        Long last = db.queryForObject("SELECT coalesce(max(version), -1) FROM pilot_projection WHERE id=?",
                Long.class, vehicle);
        boolean gap = data.get("version").asLong() > last + 1;
        var state = gap ? snapshot.apply(vehicle) : data;
        if (state.get("version").asLong() < data.get("version").asLong()) {
            throw new IllegalStateException("Owner snapshot behind event");
        }
        tx.executeWithoutResult(ignored -> {
            int inserted = db.update("INSERT INTO pilot_inbox VALUES (?,?) ON CONFLICT DO NOTHING",
                    event.get("source").asText(), UUID.fromString(event.get("id").asText()));
            if (inserted == 0) return;
            db.update("""
                    INSERT INTO pilot_projection VALUES (?, ?, ?)
                    ON CONFLICT (id) DO UPDATE SET version=excluded.version, status=excluded.status
                    WHERE pilot_projection.version < excluded.version
                    """, vehicle, state.get("version").asLong(), state.get("status").asText());
        });
        return true;
    }
}
