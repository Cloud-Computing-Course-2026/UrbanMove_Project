package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Fleet.*;
import java.util.UUID;

public final class FleetService implements FleetOperations {
    private final FleetStore store;

    public FleetService(FleetStore store) {
        this.store = store;
    }

    @Override
    public Result<Vehicle> register(UUID vehicleId, VehicleType type) {
        return store.atomic(() -> {
            boolean created = store.insertIfAbsent(Vehicle.register(vehicleId, type));
            Vehicle current = vehicle(vehicleId);
            current.requireType(type);
            return new Result<>(current, created);
        });
    }

    @Override
    public CatalogQuery.Page catalog(CatalogQuery query) {
        int limit = query.limit();
        var rows = store.search(query.filters(), query.after(), limit + 1);
        if (rows.size() <= limit) return new CatalogQuery.Page(rows, null);
        return new CatalogQuery.Page(rows.subList(0, limit), rows.get(limit - 1).id());
    }

    @Override
    public Vehicle vehicle(UUID vehicleId) {
        return store.findVehicle(vehicleId).orElseThrow(FleetService::missingVehicle);
    }

    @Override
    public Assignment assignment(UUID operationId) {
        return store.findAssignment(operationId)
                .orElseThrow(() -> new Failure("NOT_FOUND", "Assignment not found"));
    }

    @Override
    public Result<Assignment> claim(UUID operationId, UUID vehicleId) {
        return store.atomic(() -> {
            store.lockOperation(operationId);
            var existing = store.findAssignment(operationId);
            if (existing.isPresent()) {
                Assignment previous = existing.get();
                previous.requireVehicle(vehicleId);
                return new Result<>(previous, false);
            }
            Vehicle vehicle = store.lockVehicle(vehicleId).orElseThrow(FleetService::missingVehicle);
            Vehicle assigned = vehicle.assign();
            Assignment assignment = new Assignment(operationId, vehicleId, null);
            store.insertAssignment(assignment);
            store.updateVehicle(assigned);
            return new Result<>(assignment, true);
        });
    }

    @Override
    public Assignment release(UUID operationId) {
        return store.atomic(() -> {
            store.lockOperation(operationId);
            Assignment current = assignment(operationId);
            // A completed operation must never touch a later claim on the same vehicle.
            if (current.released()) return current;
            Vehicle vehicle = store.lockVehicle(current.vehicleId()).orElseThrow(FleetService::missingVehicle);
            Vehicle available = vehicle.release();
            Assignment released = store.markReleased(operationId);
            store.updateVehicle(available);
            return released;
        });
    }

    private static Failure missingVehicle() {
        return new Failure("NOT_FOUND", "Vehicle not found");
    }
}
