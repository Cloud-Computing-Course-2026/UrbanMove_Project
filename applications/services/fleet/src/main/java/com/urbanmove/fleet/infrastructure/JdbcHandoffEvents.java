package com.urbanmove.fleet.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.fleet.domain.AssignmentControl.Receipt;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Queue an immutable control fact in the same transaction as its receipt. */
@Component
public class JdbcHandoffEvents {
    static final String TYPE = "urbanmove.fleet.AssignmentHandoffChanged.v1";
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public JdbcHandoffEvents(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(Receipt receipt) {
        UUID eventId = UUID.randomUUID();
        UUID requestId = FleetTrace.currentOr(eventId);
        String operation = receipt.operationId().toString();
        String handoff = receipt.binding().handoffId().toString();
        var event = json.createObjectNode().put("specversion", "1.0").put("source", "/urbanmove/fleet")
                .put("id", eventId.toString()).put("type", TYPE).put("time", receipt.recordedAt().toString())
                .put("subject", operation).put("correlationid", handoff)
                .put("datacontenttype", "application/json").put("dataschema", "urn:urbanmove:fleet:handoff:1.0.0");
        event.putObject("data").put("operationId", operation).put("handoffId", handoff)
                .put("vehicleId", receipt.vehicleId().toString()).put("phase", receipt.phase().name())
                .put("controlVersion", receipt.controlVersion());
        db.update("""
                INSERT INTO fleet_outbox(event_id, handoff_operation_id, control_version, routing_key, payload, request_id)
                VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?)
                """, eventId, receipt.operationId(), receipt.controlVersion(), TYPE, event.toString(), requestId);
        FleetTrace.enqueued(requestId, eventId);
    }
}
