package com.urbanmove.fleet.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.fleet.application.InventoryCommand;
import com.urbanmove.fleet.application.CatalogQuery;
import com.urbanmove.fleet.application.PurchaseStore;
import com.urbanmove.fleet.domain.Purchase;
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
public class JdbcFleetStore implements PurchaseStore {
    private static final RowMapper<Vehicle> VEHICLE = (rs, row) -> new Vehicle(
            rs.getObject("id", UUID.class), VehicleType.valueOf(rs.getString("vehicle_type")),
            rs.getString("status"), rs.getLong("version"), rs.getString("model"),
            rs.getString("manufacturer"), rs.getObject("purchase_date", java.time.LocalDate.class),
            "ASSIGNED".equals(rs.getString("status")) && rs.getObject("work_order_id") != null);
    private static final RowMapper<Assignment> ASSIGNMENT = (rs, row) -> {
        var released = rs.getTimestamp("released_at");
        return new Assignment(rs.getObject("operation_id", UUID.class),
                rs.getObject("vehicle_id", UUID.class), released == null ? null : released.toInstant(), rs.getString("holder"));
    };
    private final JdbcTemplate jdbc;

    private final ObjectMapper json;

    private final io.micrometer.core.instrument.MeterRegistry meters;

    public JdbcFleetStore(JdbcTemplate jdbc, ObjectMapper json, io.micrometer.core.instrument.MeterRegistry meters) {
        this.meters = meters;
        this.json = json;
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public <T> T atomic(Supplier<T> work) {
        return meters.timer("fleet.transaction").record(work);
    }

    @Override
    public List<Entry> history(UUID id, long after, int fetchSize) {
        return jdbc.query("""
                SELECT occurred_at, operation, version, previous_status, status, pending_withdrawal
                FROM vehicle_history WHERE vehicle_id = ? AND version > ? ORDER BY version LIMIT ?
                """, (rs, row) -> new Entry(rs.getTimestamp(1).toInstant(), rs.getString(2),
                        rs.getLong(3), rs.getString(4), rs.getString(5), rs.getBoolean(6)), id, after, fetchSize);
    }

    @Override
    public void append(ChangeRecord change) {
        var v = change.after();
        var time = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        jdbc.update("""
                INSERT INTO vehicle_history(vehicle_id, version, occurred_at, operation, previous_status,
                    status, pending_withdrawal, operation_id, work_order_id, actor, reason)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, v.id(), v.version(), java.sql.Timestamp.from(time), change.operation(),
                change.before() == null ? null : change.before().status(), v.status(), v.pendingWithdrawal(),
                change.operationId(), change.workOrderId(), change.actor(), change.reason());

        UUID eventId = UUID.randomUUID();
        boolean purchased = change.operation().equals("VehiclePurchased");
        String type = "urbanmove.fleet." + change.operation() + (purchased ? ".v2" : ".v1");
        var event = json.createObjectNode().put("specversion", "1.0").put("source", "/urbanmove/fleet")
                .put("id", eventId.toString()).put("type", type).put("time", time.toString())
                .put("subject", v.id().toString()).put("correlationid", change.operationId().toString())
                .put("datacontenttype", "application/json").put("dataschema",
                        purchased ? "urn:urbanmove:fleet:purchase:2.0.0" : "urn:urbanmove:fleet:vehicle:1.0.0");
        var data = event.putObject("data").put("vehicleId", v.id().toString())
                .put("vehicleType", v.vehicleType().name()).put("version", v.version())
                .put("status", v.status()).put("pendingWithdrawal", v.pendingWithdrawal())
                .put("operationId", change.operationId().toString());
        if (purchased) data.put("batchId", change.operationId().toString());
        if (change.workOrderId() != null) data.put("workOrderId", change.workOrderId().toString());
        UUID requestId = FleetTrace.currentOr(eventId);
        jdbc.update("""
                INSERT INTO fleet_outbox(event_id, vehicle_id, version, routing_key, payload, request_id)
                VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?)
                """, eventId, v.id(), v.version(), type, encode(event), requestId);
        FleetTrace.enqueued(requestId, eventId);
    }

    @Override
    public boolean insertIfAbsent(Vehicle vehicle) {
        return jdbc.update("""
                INSERT INTO assets(id, vehicle_type, status, version, model, manufacturer, purchase_date)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO NOTHING
                """, vehicle.id(), vehicle.vehicleType().name(), vehicle.status(), vehicle.version(),
                vehicle.model(), vehicle.manufacturer(), vehicle.purchaseDate()) == 1;
    }

    @Override
    public Optional<Purchase> purchase(UUID id) {
        return jdbc.query("""
                SELECT supplier, purchase_date, currency, vehicle_id, vehicle_type, model, manufacturer, unit_cost_minor
                FROM fleet_purchases JOIN fleet_purchase_items USING(batch_id) WHERE batch_id = ?
                """, rs -> {
                    if (!rs.next()) return Optional.<Purchase>empty();
                    var supplier = rs.getString(1);
                    var date = rs.getObject(2, java.time.LocalDate.class);
                    var currency = rs.getString(3);
                    var lines = new ArrayList<Purchase.Line>();
                    do {
                        lines.add(new Purchase.Line(rs.getObject(4, UUID.class), VehicleType.valueOf(rs.getString(5)),
                                rs.getString(6), rs.getString(7), rs.getLong(8)));
                    } while (rs.next());
                    return Optional.of(new Purchase(id, supplier, date, currency, lines));
                }, id);
    }

    @Override
    public void savePurchase(Purchase purchase, String actor) {
        jdbc.update("""
                INSERT INTO fleet_purchases(batch_id, supplier, purchase_date, currency, actor)
                VALUES (?, ?, ?, ?, ?)
                """, purchase.batchId(), purchase.supplier(), purchase.purchaseDate(), purchase.currency(), actor);
        jdbc.batchUpdate("""
                INSERT INTO fleet_purchase_items(vehicle_id, batch_id, vehicle_type, model, manufacturer, unit_cost_minor)
                VALUES (?, ?, ?, ?, ?, ?)
                """, purchase.vehicles(), 100, (ps, line) -> {
                    ps.setObject(1, line.vehicleId());
                    ps.setObject(2, purchase.batchId());
                    ps.setString(3, line.vehicleType().name());
                    ps.setString(4, line.model());
                    ps.setString(5, line.manufacturer());
                    ps.setLong(6, line.unitCostMinor());
                });
    }

    @Override
    public List<Vehicle> search(CatalogQuery.Filters filters, UUID after, int fetchSize) {
        var sql = new StringBuilder("""
                SELECT id, vehicle_type, status, version, model, manufacturer, purchase_date, work_order_id
                FROM assets WHERE status <> 'RETIRED'
                """);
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
        return meters.timer("fleet.lock", "kind", "vehicle").record(() ->
                jdbc.query("SELECT * FROM assets WHERE id = ? FOR UPDATE", VEHICLE, id).stream().findFirst());
    }

    @Override
    public void updateVehicle(Vehicle vehicle) {
        jdbc.update("""
                UPDATE assets SET status = ?, version = ?, model = ?, manufacturer = ?, purchase_date = ?
                WHERE id = ?
                """, vehicle.status(), vehicle.version(), vehicle.model(), vehicle.manufacturer(),
                vehicle.purchaseDate(), vehicle.id());
    }

    @Override
    public Activity activity(UUID vehicleId) {
        // The caller holds the asset lock, shared with claim/release and withdrawals and future transfers.
        return jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM assignments WHERE vehicle_id = assets.id AND released_at IS NULL),
                       transfer_id IS NOT NULL, work_order_id, retirement_clearance
                FROM assets WHERE id = ?
                """, (rs, row) -> new Activity(rs.getBoolean(1), rs.getBoolean(2),
                        rs.getObject(3, UUID.class), rs.getObject(4, UUID.class)), vehicleId);
    }

    @Override
    public boolean startWithdrawal(UUID vehicleId, UUID workOrderId) {
        // Unique across vehicles, even when two callers lock different assets.
        int inserted = jdbc.update("""
                INSERT INTO withdrawal_orders(work_order_id, vehicle_id) VALUES (?, ?)
                ON CONFLICT (work_order_id) DO NOTHING
                """, workOrderId, vehicleId);
        if (inserted == 0) return false;
        jdbc.update("UPDATE assets SET work_order_id = ? WHERE id = ?", workOrderId, vehicleId);
        return true;
    }

    @Override
    public void finishWithdrawal(UUID vehicleId, UUID workOrderId) {
        int cleared = jdbc.update("""
                UPDATE assets SET work_order_id = NULL WHERE id = ? AND work_order_id = ?
                AND retirement_clearance IS NULL
                """, vehicleId, workOrderId);
        if (cleared != 1) throw new Failure("CONFLICT", "Work order is no longer current");
    }

    private static String action(InventoryCommand command) {
        if (command.change() instanceof Edit) return "EDIT";
        if (command.change() instanceof Retirement) return "RETIRE";
        if (command.change() instanceof Withdrawal) return "WITHDRAW";
        if (command.change() instanceof ReturnToService) return "RETURN";
        throw new IllegalArgumentException("Unknown inventory change");
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Inventory serialization failed", e);
        }
    }

    @Override
    public Optional<Vehicle> replay(InventoryCommand command) {
        return jdbc.query("""
                SELECT vehicle_id = ? AND vehicle_id = ? AND action = ? AND expected_version = ?
                       AND request_body = CAST(? AS jsonb) AS matches, result
                FROM inventory_changes WHERE actor = ? AND request_key = ?
                """, (rs, row) -> {
            if (!rs.getBoolean("matches")) {
                throw new Failure("CONFLICT", "Idempotency key already used for a different request");
            }
            try {
                return json.readValue(rs.getString("result"), Vehicle.class);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Invalid stored inventory result", e);
            }
        }, command.vehicleId(), command.expectedId(), action(command), command.expectedVersion(),
                encode(command.change()), command.actor(), command.key()).stream().findFirst();
    }

    @Override
    public void recordChange(InventoryCommand command, Vehicle result) {
        jdbc.update("""
                INSERT INTO inventory_changes
                    (actor, request_key, vehicle_id, action, expected_version, request_body, result)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb))
                """, command.actor(), command.key(), command.vehicleId(), action(command),
                command.expectedVersion(), encode(command.change()), encode(result));
    }

    @Override
    public Optional<Assignment> findAssignment(UUID operationId) {
        return jdbc.query("SELECT * FROM assignments WHERE operation_id = ?", ASSIGNMENT, operationId)
                .stream().findFirst();
    }

    @Override
    public void insertAssignment(Assignment assignment) {
        jdbc.update("INSERT INTO assignments(id, vehicle_id, operation_id, holder) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), assignment.vehicleId(), assignment.operationId(), assignment.holder());
    }

    @Override
    public Assignment markReleased(UUID operationId) {
        return jdbc.query("""
                UPDATE assignments SET released_at = CURRENT_TIMESTAMP, control_version = 1
                WHERE operation_id = ? AND released_at IS NULL AND control_version = 0
                RETURNING operation_id, vehicle_id, released_at, holder
                """, ASSIGNMENT, operationId).stream().findFirst()
                .orElseThrow(() -> new Failure("CONFLICT", "Handoff requires versioned release"));
    }

    @Override
    public void lockOperation(UUID operationId) {
        // Same operation, including conflicting payloads, serializes across all service replicas.
        // Hash collisions only serialize unrelated requests; they cannot change their identity.
        meters.timer("fleet.lock", "kind", "operation").record(() -> jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            try (var statement = connection.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
                statement.setLong(1, operationId.getMostSignificantBits() ^ operationId.getLeastSignificantBits());
                statement.execute();
            }
            return null;
        }));
    }
}
