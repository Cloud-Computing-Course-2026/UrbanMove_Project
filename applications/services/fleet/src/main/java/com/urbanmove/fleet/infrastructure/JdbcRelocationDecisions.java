package com.urbanmove.fleet.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.fleet.application.RelocationDecisions.Store;
import com.urbanmove.fleet.domain.RelocationDecision;
import com.urbanmove.fleet.domain.RelocationDecision.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcRelocationDecisions implements Store {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    JdbcRelocationDecisions(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    public void lock(UUID id) {
        db.queryForObject("SELECT proposal_id FROM relocation_proposals WHERE proposal_id = ? FOR UPDATE", UUID.class, id);
    }

    private RelocationDecision request(ResultSet rs) throws SQLException {
        return new RelocationDecision(rs.getObject("proposal_id", UUID.class), rs.getObject("actor", UUID.class),
                rs.getObject("vehicle_id", UUID.class), rs.getObject("vehicle_version", Long.class),
                rs.getObject("evidence_id", UUID.class), rs.getString("reason"));
    }

    public Attempt current(UUID id) {
        return db.query("SELECT * FROM relocation_decisions WHERE proposal_id = ? AND phase <> 'FAILED'",
                (rs, row) -> new Attempt(request(rs), rs.getObject("operation_id", UUID.class),
                        rs.getObject("abort_id", UUID.class), Phase.valueOf(rs.getString("phase")),
                        rs.getString("error_code")), id).stream().findFirst().orElse(null);
    }

    public boolean insert(Attempt a) {
        var d = a.decision();
        return db.update("""
                INSERT INTO relocation_decisions(operation_id,proposal_id,actor,vehicle_id,vehicle_version,
                    evidence_id,abort_id,reason,phase) VALUES (?,?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING
                """, a.operationId(), d.proposalId(), d.actor(), d.vehicleId(), d.vehicleVersion(),
                d.evidenceId(), a.abortId(), d.reason(), a.phase().name()) == 1;
    }

    public boolean claim(UUID operation, UUID worker) {
        return db.update("""
                UPDATE relocation_decisions SET worker=?, lease_until=now()+interval '1 minute'
                WHERE operation_id=? AND phase IN ('PREPARING','ABORTING')
                    AND (lease_until IS NULL OR lease_until < now())
                """, worker, operation) == 1;
    }

    public void release(UUID operation, UUID worker) {
        db.update("UPDATE relocation_decisions SET worker=NULL, lease_until=NULL WHERE operation_id=? AND worker=?",
                operation, worker);
    }

    public void phase(UUID operation, Phase phase, String error) {
        db.update("UPDATE relocation_decisions SET phase=?, error_code=?, changed_at=now() WHERE operation_id=?",
                phase.name(), error, operation);
    }

    public List<RelocationDecision> due() {
        return db.query("""
                WITH due AS (
                    SELECT operation_id FROM relocation_decisions
                    WHERE phase IN ('PREPARING','ABORTING') AND changed_at < now() - interval '1 minute'
                    ORDER BY changed_at LIMIT 10 FOR UPDATE SKIP LOCKED
                )
                UPDATE relocation_decisions d SET changed_at=now() FROM due
                WHERE d.operation_id=due.operation_id RETURNING d.*
                """, (rs, row) -> request(rs));
    }

    public Order order(UUID id) {
        return db.query("""
                SELECT * FROM relocation_orders JOIN relocation_proposals ON proposal_id = order_id WHERE order_id=?
                """, (rs, row) -> new Order(id, rs.getObject("vehicle_id", UUID.class),
                rs.getObject("origin_station_id", UUID.class), rs.getObject("destination_station_id", UUID.class),
                rs.getObject("responsible_id", UUID.class), rs.getString("state"), rs.getLong("version"),
                rs.getLong("vehicle_version")), id).stream().findFirst().orElse(null);
    }

    public void reserve(Order order, UUID operation) {
        db.update("UPDATE assets SET transfer_id=? WHERE id=?", order.orderId(), order.vehicleId());
        db.update("""
                INSERT INTO relocation_orders(order_id,operation_id,vehicle_id,responsible_id,state,version,vehicle_version)
                VALUES (?,?,?,?,?,?,?)
                """, order.orderId(), operation, order.vehicleId(), order.responsibleId(), order.state(),
                order.version(), order.vehicleVersion());
        append(order);
    }

    void append(Order order) {
        UUID eventId = UUID.randomUUID();
        UUID trace = FleetTrace.currentOr(eventId);
        String suffix = switch (order.state()) {
            case "RESERVED" -> "Created";
            case "COMPLETED" -> "Completed";
            default -> "Changed";
        };
        String type = "urbanmove.fleet.relocation.RelocationOrder" + suffix + ".v1";
        String id = order.orderId().toString();
        var event = json.createObjectNode().put("specversion", "1.0").put("source", "/urbanmove/fleet")
                .put("id", eventId.toString()).put("type", type).put("time", Instant.now().toString())
                .put("subject", id).put("correlationid", id).put("datacontenttype", "application/json")
                .put("dataschema", "urn:urbanmove:fleet:relocation:1.0.0");
        event.putObject("data").put("orderId", id).put("vehicleId", order.vehicleId().toString())
                .put("originStationId", order.originStationId().toString())
                .put("destinationStationId", order.destinationStationId().toString())
                .put("state", order.state()).put("version", order.version()).put("vehicleVersion", order.vehicleVersion());
        db.update("""
                INSERT INTO fleet_outbox(event_id,relocation_order_id,relocation_version,routing_key,payload,request_id)
                VALUES (?,?,?,?,CAST(? AS jsonb),?)
                """, eventId, order.orderId(), order.version(), type, event.toString(), trace);
        FleetTrace.enqueued(trace, eventId);
    }
}
