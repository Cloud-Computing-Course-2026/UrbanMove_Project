package com.urbanmove.reservations.infrastructure.persistence;

import static com.urbanmove.reservations.infrastructure.persistence.Timestamps.instant;
import static com.urbanmove.reservations.infrastructure.persistence.Timestamps.utc;

import com.urbanmove.reservations.application.VehicleAssignmentRepository;
import com.urbanmove.reservations.domain.AssignmentPhase;
import com.urbanmove.reservations.domain.VehicleAssignment;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcVehicleAssignmentRepository implements VehicleAssignmentRepository {
    private final JdbcClient jdbc;

    JdbcVehicleAssignmentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(VehicleAssignment assignment) {
        withMutableColumns(jdbc.sql("""
                INSERT INTO fleet_assignments (operation_id, reservation_id, phase, version, control_tag, release_key,
                    attempts, next_action_at)
                VALUES (:operationId, :reservationId, :phase, :version, :controlTag, :releaseKey,
                    :attempts, :nextActionAt)"""), assignment)
                .param("reservationId", assignment.reservationId())
                .update();
    }

    @Override
    public Optional<VehicleAssignment> findByReservation(UUID reservationId) {
        return jdbc.sql("SELECT * FROM fleet_assignments WHERE reservation_id = :reservationId")
                .param("reservationId", reservationId)
                .query(JdbcVehicleAssignmentRepository::toAssignment).optional();
    }

    @Override
    public Optional<VehicleAssignment> lockNextDue(Instant now) {
        return jdbc.sql("""
                SELECT * FROM fleet_assignments WHERE next_action_at <= :now
                ORDER BY next_action_at LIMIT 1 FOR UPDATE SKIP LOCKED""")
                .param("now", utc(now))
                .query(JdbcVehicleAssignmentRepository::toAssignment).optional();
    }

    @Override
    public boolean update(VehicleAssignment changed) {
        return withMutableColumns(jdbc.sql("""
                UPDATE fleet_assignments SET phase = :phase, version = :version, control_tag = :controlTag,
                    release_key = :releaseKey, attempts = :attempts, next_action_at = :nextActionAt
                WHERE operation_id = :operationId AND version = :version - 1"""), changed)
                .update() == 1;
    }

    private static VehicleAssignment toAssignment(ResultSet row, int rowNumber) throws SQLException {
        return new VehicleAssignment(row.getObject("operation_id", UUID.class),
                row.getObject("reservation_id", UUID.class), AssignmentPhase.valueOf(row.getString("phase")),
                row.getLong("version"), row.getString("control_tag"), row.getObject("release_key", UUID.class),
                row.getInt("attempts"), instant(row, "next_action_at"));
    }

    private static JdbcClient.StatementSpec withMutableColumns(JdbcClient.StatementSpec sql,
                                                               VehicleAssignment assignment) {
        return sql.param("operationId", assignment.operationId())
                .param("phase", assignment.phase().name())
                .param("version", assignment.version())
                .param("controlTag", assignment.controlTag())
                .param("releaseKey", assignment.releaseKey())
                .param("attempts", assignment.attempts())
                .param("nextActionAt", utc(assignment.nextActionAt()));
    }
}
