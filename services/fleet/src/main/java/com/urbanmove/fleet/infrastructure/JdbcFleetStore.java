package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.application.CatalogQuery;
import com.urbanmove.fleet.application.FleetStore;
import com.urbanmove.fleet.domain.Fleet.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcFleetStore implements FleetStore {
    private static final RowMapper<Vehicle> VEHICLE = (rs, row) -> new Vehicle(
            rs.getObject("id", UUID.class), VehicleType.valueOf(rs.getString("vehicle_type")),
            rs.getString("status"), rs.getLong("version"));
    private static final RowMapper<Assignment> ASSIGNMENT = (rs, row) -> {
        var released = rs.getTimestamp("released_at");
        return new Assignment(rs.getObject("operation_id", UUID.class),
                rs.getObject("vehicle_id", UUID.class), released == null ? null : released.toInstant());
    };
    private final JdbcTemplate jdbc;

    public JdbcFleetStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public <T> T atomic(Supplier<T> work) {
        return work.get();
    }

    @Override
    public boolean insertIfAbsent(Vehicle vehicle) {
        return jdbc.update("""
                INSERT INTO assets(id, vehicle_type, status, version) VALUES (?, ?, ?, ?)
                ON CONFLICT (id) DO NOTHING
                """, vehicle.id(), vehicle.vehicleType().name(), vehicle.status(), vehicle.version()) == 1;
    }

    @Override
    public List<Vehicle> search(CatalogQuery.Filters filters, UUID after, int fetchSize) {
        var sql = new StringBuilder("SELECT id, vehicle_type, status, version FROM assets WHERE status <> 'RETIRED'");
        var args = new ArrayList<Object>();
        if (filters.id() != null) {
            sql.append(" AND id = ?");
            args.add(filters.id());
        }
        if (filters.vehicleType() != null) {
            sql.append(" AND vehicle_type = ?");
            args.add(filters.vehicleType().name());
        }
        if (filters.status() != null) {
            sql.append(" AND status = ?");
            args.add(filters.status().name());
        }
        if (after != null) {
            sql.append(" AND id > ?");
            args.add(after);
        }
        sql.append(" ORDER BY id ASC LIMIT ?");
        args.add(fetchSize);
        return jdbc.query(sql.toString(), VEHICLE, args.toArray());
    }

    @Override
    public Optional<Vehicle> findVehicle(UUID id) {
        return jdbc.query("SELECT * FROM assets WHERE id = ?", VEHICLE, id).stream().findFirst();
    }

    @Override
    public Optional<Vehicle> lockVehicle(UUID id) {
        return jdbc.query("SELECT * FROM assets WHERE id = ? FOR UPDATE", VEHICLE, id).stream().findFirst();
    }

    @Override
    public void updateVehicle(Vehicle vehicle) {
        jdbc.update("UPDATE assets SET status = ?, version = ? WHERE id = ?",
                vehicle.status(), vehicle.version(), vehicle.id());
    }

    @Override
    public Optional<Assignment> findAssignment(UUID operationId) {
        return jdbc.query("SELECT * FROM assignments WHERE operation_id = ?", ASSIGNMENT, operationId)
                .stream().findFirst();
    }

    @Override
    public void insertAssignment(Assignment assignment) {
        jdbc.update("INSERT INTO assignments(id, vehicle_id, operation_id) VALUES (?, ?, ?)",
                UUID.randomUUID(), assignment.vehicleId(), assignment.operationId());
    }

    @Override
    public Assignment markReleased(UUID operationId) {
        return jdbc.queryForObject("""
                UPDATE assignments SET released_at = CURRENT_TIMESTAMP
                WHERE operation_id = ? AND released_at IS NULL
                RETURNING operation_id, vehicle_id, released_at
                """, ASSIGNMENT, operationId);
    }

    @Override
    public void lockOperation(UUID operationId) {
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
