package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.application.FleetOperations;
import com.urbanmove.fleet.domain.Fleet.*;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class JdbcFleetOperations implements FleetOperations {
    private static final RowMapper<Vehicle> VEHICLE = (rs, row) -> new Vehicle(
            rs.getObject("id", UUID.class), VehicleType.valueOf(rs.getString("vehicle_type")),
            rs.getString("status"), rs.getLong("version"));
    private static final RowMapper<Assignment> ASSIGNMENT = (rs, row) -> {
        var released = rs.getTimestamp("released_at");
        return new Assignment(rs.getObject("operation_id", UUID.class),
                rs.getObject("vehicle_id", UUID.class), released == null ? null : released.toInstant());
    };
    private final JdbcTemplate jdbc;
    public JdbcFleetOperations(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public Result<Vehicle> register(UUID vehicleId, VehicleType type) {
        int inserted = jdbc.update("INSERT INTO assets(id, vehicle_type, status) VALUES (?, ?, 'AVAILABLE') ON CONFLICT (id) DO NOTHING",
                vehicleId, type.name());
        Vehicle current = vehicle(vehicleId);
        if (current.vehicleType() != type) throw new Failure("CONFLICT", "Vehicle already registered with a different type");
        return new Result<>(current, inserted == 1);
    }

    @Override
    @Transactional(readOnly = true)
    public Vehicle vehicle(UUID vehicleId) { return vehicle(vehicleId, false); }

    private Vehicle vehicle(UUID vehicleId, boolean lock) {
        return jdbc.query("SELECT * FROM assets WHERE id = ?" + (lock ? " FOR UPDATE" : ""), VEHICLE, vehicleId)
                .stream().findFirst().orElseThrow(() -> new Failure("NOT_FOUND", "Vehicle not found"));
    }

    @Override
    public Result<Assignment> claim(UUID operationId, UUID vehicleId) {
        lockOperation(operationId);
        var existing = jdbc.query("SELECT * FROM assignments WHERE operation_id = ?", ASSIGNMENT, operationId);
        if (!existing.isEmpty()) {
            Assignment previous = existing.get(0);
            if (!previous.vehicleId().equals(vehicleId)) throw new Failure("CONFLICT", "Operation belongs to another vehicle");
            // A retry after release returns the terminal state and never reacquires the vehicle.
            return new Result<>(previous, false);
        }
        Vehicle current = vehicle(vehicleId, true);
        if (!"AVAILABLE".equals(current.status())) throw new Failure("CONFLICT", "Vehicle is not available");
        jdbc.update("INSERT INTO assignments(id, vehicle_id, operation_id) VALUES (?, ?, ?)", UUID.randomUUID(), vehicleId, operationId);
        jdbc.update("UPDATE assets SET status = 'ASSIGNED', version = version + 1 WHERE id = ?", vehicleId);
        return new Result<>(assignment(operationId), true);
    }

    @Override
    @Transactional(readOnly = true)
    public Assignment assignment(UUID operationId) {
        return jdbc.query("SELECT * FROM assignments WHERE operation_id = ?", ASSIGNMENT, operationId)
                .stream().findFirst().orElseThrow(() -> new Failure("NOT_FOUND", "Assignment not found"));
    }

    @Override
    public Assignment release(UUID operationId) {
        lockOperation(operationId);
        Assignment current = assignment(operationId);
        if (current.releasedAt() != null) return current;
        vehicle(current.vehicleId(), true);
        jdbc.update("UPDATE assignments SET released_at = CURRENT_TIMESTAMP WHERE operation_id = ?", operationId);
        jdbc.update("UPDATE assets SET status = 'AVAILABLE', version = version + 1 WHERE id = ?", current.vehicleId());
        return assignment(operationId);
    }

    private void lockOperation(UUID operationId) {
        // Same operation, including conflicting payloads, serializes across all service replicas.
        // Hash collisions only serialize unrelated requests; they cannot change their identity.
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            try (var statement = connection.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
                statement.setLong(1, operationId.getMostSignificantBits() ^ operationId.getLeastSignificantBits());
                statement.execute();
            }
            return null;
        });
    }
}
