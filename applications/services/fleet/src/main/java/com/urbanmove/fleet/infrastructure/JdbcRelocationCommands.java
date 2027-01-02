package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.application.RelocationCommands.Store;
import com.urbanmove.fleet.application.RelocationCommands.Work;
import com.urbanmove.fleet.domain.Fleet.Failure;
import com.urbanmove.fleet.domain.RelocationCommand;
import com.urbanmove.fleet.domain.RelocationCommand.Action;
import com.urbanmove.fleet.domain.RelocationDecision.Order;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcRelocationCommands implements Store {
    private final JdbcTemplate db;
    private final JdbcRelocationDecisions events;

    JdbcRelocationCommands(JdbcTemplate db, JdbcRelocationDecisions events) {
        this.db = db;
        this.events = events;
    }

    public void lock(UUID id) {
        db.queryForList("SELECT order_id FROM relocation_orders WHERE order_id=? FOR UPDATE", UUID.class, id);
    }

    private RelocationCommand request(ResultSet rs) throws SQLException {
        return new RelocationCommand(rs.getObject("order_id", UUID.class), rs.getObject("command_id", UUID.class),
                rs.getObject("actor", UUID.class), rs.getLong("expected_version"),
                Action.valueOf(rs.getString("action")), rs.getObject("evidence_id", UUID.class), rs.getString("reason"));
    }

    public Work find(Order order, UUID command) {
        return db.query("SELECT * FROM relocation_commands WHERE order_id=? AND command_id=?", (rs, row) -> {
            var c = request(rs);
            String state = rs.getString("result_state");
            Order receipt = state == null ? null : new Order(order.orderId(), order.vehicleId(), order.originStationId(),
                    order.destinationStationId(), order.responsibleId(), state, c.expectedVersion() + 1,
                    rs.getLong("vehicle_version"));
            return new Work(c, rs.getObject("station_intent", UUID.class), rs.getObject("worker", UUID.class),
                    rs.getString("phase"), receipt);
        }, order.orderId(), command).stream().findFirst().orElse(null);
    }

    public boolean insert(RelocationCommand c, UUID intent) {
        if (c.action() == Action.CANCEL) {
            db.update("""
                    UPDATE relocation_commands SET phase='SUPPRESSED', worker=NULL, lease_until=NULL
                    WHERE order_id=? AND phase='AUTHORIZE' AND (worker IS NULL OR lease_until < now())
                    """, c.orderId());
        }
        return db.update("""
                INSERT INTO relocation_commands(order_id,command_id,actor,expected_version,action,reason,
                    evidence_id,station_intent,phase) VALUES (?,?,?,?,?,?,?,?,'PENDING') ON CONFLICT DO NOTHING
                """, c.orderId(), c.commandId(), c.actor(), c.expectedVersion(), c.action().name(),
                c.reason(), c.evidenceId(), intent) == 1;
    }

    public boolean claim(RelocationCommand c, UUID worker) {
        return db.update("""
                UPDATE relocation_commands SET worker=?,lease_until=now()+interval '1 minute'
                WHERE order_id=? AND command_id=? AND (worker IS NULL OR lease_until<now())
                """, worker, c.orderId(), c.commandId()) == 1;
    }

    public void unlock(RelocationCommand c, UUID worker) {
        db.update("""
                UPDATE relocation_commands SET worker=NULL,lease_until=NULL
                WHERE order_id=? AND command_id=? AND worker=?
                """, c.orderId(), c.commandId(), worker);
    }

    public void phase(RelocationCommand c, String phase) {
        db.update("UPDATE relocation_commands SET phase=? WHERE order_id=? AND command_id=?",
                phase, c.orderId(), c.commandId());
    }

    public boolean matches(Order order, UUID operation) {
        return Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM assets a JOIN relocation_orders o ON o.order_id=a.transfer_id
                    WHERE a.id=? AND o.order_id=? AND o.operation_id=? AND o.vehicle_id=a.id)
                """, Boolean.class, order.vehicleId(), order.orderId(), operation));
    }

    public void commit(RelocationCommand c, Order next) {
        if (next.state().equals("COMPLETED") || next.state().equals("CANCELLED")) {
            if (db.update("UPDATE assets SET transfer_id=NULL WHERE id=? AND transfer_id=?",
                    next.vehicleId(), next.orderId()) != 1) throw new Failure("CONFLICT", "Transfer changed");
        }
        db.update("UPDATE relocation_orders SET state=?,version=?,vehicle_version=? WHERE order_id=?",
                next.state(), next.version(), next.vehicleVersion(), next.orderId());
        db.update("""
                UPDATE relocation_commands SET phase=?, result_state=?, vehicle_version=?, committed_at=now()
                WHERE order_id=? AND command_id=?
                """, c.action() == Action.START ? "AUTHORIZE" : "DONE", next.state(), next.vehicleVersion(),
                c.orderId(), c.commandId());
        events.append(next);
    }

    public List<RelocationCommand> due() {
        return db.query("""
                WITH due AS (
                    SELECT order_id,command_id FROM relocation_commands WHERE phase IN ('PENDING','AUTHORIZE')
                    AND retry_at < now() AND (worker IS NULL OR lease_until < now())
                    ORDER BY retry_at LIMIT 10 FOR UPDATE SKIP LOCKED
                )
                UPDATE relocation_commands c SET retry_at=now()+interval '1 minute' FROM due
                WHERE c.order_id=due.order_id AND c.command_id=due.command_id RETURNING c.*
                """, (rs, row) -> request(rs));
    }
}
