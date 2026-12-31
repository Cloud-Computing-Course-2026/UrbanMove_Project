package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.application.HandoffStore;
import com.urbanmove.fleet.domain.AssignmentControl;
import com.urbanmove.fleet.domain.AssignmentControl.*;
import com.urbanmove.fleet.domain.Fleet.*;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcHandoffStore implements HandoffStore {
    private final JdbcTemplate db;
    private final JdbcHandoffEvents events;

    public JdbcHandoffStore(JdbcTemplate db, JdbcHandoffEvents events) {
        this.db = db;
        this.events = events;
    }

    @Override
    public AssignmentControl load(UUID op) {
        record Row(Assignment assignment, long version) { }
        var row = db.query("""
                SELECT vehicle_id, holder, released_at, control_version
                FROM assignments WHERE operation_id = ? FOR UPDATE
                """, (rs, n) -> {
            var time = rs.getTimestamp("released_at");
            return new Row(new Assignment(op, rs.getObject("vehicle_id", UUID.class),
                    time == null ? null : time.toInstant(), rs.getString("holder")), rs.getLong("control_version"));
        }, op).stream().findFirst().orElseThrow(() -> new Failure("NOT_FOUND", "Unknown assignment"));
        var receipts = db.query("""
                SELECT handoff_id, reservation_id, ride_id, opening_operation_id, phase, control_version, recorded_at
                FROM assignment_handoffs JOIN handoff_receipts USING (operation_id)
                WHERE operation_id = ? ORDER BY control_version
                """, (rs, n) -> new Receipt(op, row.assignment().vehicleId(),
                new Binding(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getObject(4, UUID.class)),
                Phase.valueOf(rs.getString(5)), rs.getLong(6), rs.getTimestamp(7).toInstant()), op);
        return AssignmentControl.restore(row.assignment(), row.version(),
                receipts.isEmpty() ? null : receipts.get(0), receipts.size() == 2 ? receipts.get(1) : null);
    }

    private void advance(AssignmentControl control) {
        var a = control.assignment();
        int updated = db.update("""
                UPDATE assignments SET holder = ?, control_version = ?, released_at = ?
                WHERE operation_id = ? AND control_version = ? AND released_at IS NULL
                """, a.holder(), control.controlVersion(), a.released() ? Timestamp.from(a.releasedAt()) : null,
                a.operationId(), control.controlVersion() - 1);
        if (updated != 1) throw new Failure("STALE_VERSION", "Assignment control changed");
    }

    @Override
    public void record(Decision change, String actor) {
        var receipt = change.receipt();
        var binding = receipt.binding();
        if (receipt.phase() == Phase.PREPARED) {
            int inserted = db.update("""
                    INSERT INTO assignment_handoffs(operation_id, handoff_id, reservation_id, ride_id, opening_operation_id)
                    VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                    """, receipt.operationId(), binding.handoffId(), binding.reservationId(),
                    binding.rideId(), binding.openingOperationId());
            if (inserted != 1) throw new Failure("CONFLICT", "Handoff identifiers already bound");
        }
        advance(change.control());
        db.update("""
                INSERT INTO handoff_receipts(operation_id, control_version, expected_version, phase, actor, recorded_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, receipt.operationId(), receipt.controlVersion(), receipt.controlVersion() - 1,
                receipt.phase().name(), actor, Timestamp.from(receipt.recordedAt()));
        events.append(receipt);
    }

    @Override
    public Optional<ReleaseReceipt> releaseReceipt(String actor, UUID key) {
        return db.query("""
                SELECT operation_id, expected_version, result_version FROM release_receipts
                WHERE actor = ? AND request_key = ?
                """, (rs, n) -> new ReleaseReceipt(new Expected(rs.getObject(1, UUID.class), rs.getLong(2)),
                rs.getLong(3)), actor, key).stream().findFirst();
    }

    @Override
    public void recordRelease(String actor, UUID key, Expected expected, Release release) {
        if (release.changed()) advance(release.control());
        int inserted = db.update("""
                INSERT INTO release_receipts(actor, request_key, operation_id, expected_version, result_version)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, actor, key, expected.operationId(), expected.version(), release.control().controlVersion());
        if (inserted != 1) throw new Failure("CONFLICT", "Release key already used");
    }
}
