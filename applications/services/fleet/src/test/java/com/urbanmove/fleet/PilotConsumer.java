package com.urbanmove.fleet;

import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.JsonSchema;
import com.urbanmove.fleet.infrastructure.PilotInbox;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Test subscriber. Its only source of authoritative snapshots is the owner's HTTP API. */
final class PilotConsumer {
    private final JdbcTemplate db;
    private final PilotInbox inbox;
    private final Function<UUID, JsonNode> snapshot;
    final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    static JsonSchema schema() {
        return PilotInbox.schema();
    }

    PilotConsumer(JdbcTemplate db, TransactionTemplate tx, Function<UUID, JsonNode> snapshot) {
        this.db = db;
        inbox = new PilotInbox(db, tx, meters);
        this.snapshot = snapshot;
        db.execute("CREATE TABLE IF NOT EXISTS pilot_projection (id uuid PRIMARY KEY, version bigint, status text)");
        db.execute("TRUNCATE fleet_pilot_inbox, pilot_projection");
    }

    boolean accept(JsonNode event) {
        return inbox.accept(event, () -> project(event));
    }

    private void project(JsonNode event) {
        UUID vehicle = UUID.fromString(event.get("subject").asText());
        var data = event.get("data");
        Long last = db.queryForObject("SELECT coalesce(max(version), -1) FROM pilot_projection WHERE id=?",
                Long.class, vehicle);
        boolean gap = data.get("version").asLong() > last + 1;
        var state = gap ? snapshot.apply(vehicle) : data;
        if (state.get("version").asLong() < data.get("version").asLong()) {
            throw new IllegalStateException("Owner snapshot behind event");
        }
        db.update("""
                INSERT INTO pilot_projection VALUES (?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET version=excluded.version, status=excluded.status
                WHERE pilot_projection.version < excluded.version
                """, vehicle, state.get("version").asLong(), state.get("status").asText());
    }
}
