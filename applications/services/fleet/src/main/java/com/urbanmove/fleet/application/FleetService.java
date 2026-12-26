package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Fleet.*;
import java.time.LocalDate;
import java.time.ZoneOffset;
import com.urbanmove.fleet.application.VehicleHistory.ChangeRecord;
import java.util.List;
import java.util.UUID;

public final class FleetService implements FleetOperations {
    private final FleetStore store;

    public FleetService(FleetStore store) {
        this.store = store;
    }

    @Override
    public Result<Vehicle> register(UUID vehicleId, VehicleType type, String actor) {
        return store.atomic(() -> {
            boolean created = store.insertIfAbsent(Vehicle.register(vehicleId, type));
            Vehicle current = vehicle(vehicleId);
            current.requireType(type);
            if (created) store.append(new ChangeRecord("VehicleRegistered", null, current,
                    vehicleId, null, actor, null));
            return new Result<>(current, created);
        });
    }

    @Override
    public Vehicle changeInventory(InventoryCommand command) {
        return store.atomic(() -> {
            store.lockOperation(command.key());
            var previous = store.replay(command);
            if (previous.isPresent()) return previous.get();

            Vehicle current = store.lockVehicle(command.vehicleId()).orElseThrow(FleetService::missingVehicle);
            if (!current.id().equals(command.expectedId()) || current.version() != command.expectedVersion()) {
                throw new Failure("STALE_VERSION", "Read the current vehicle before editing");
            }
            Vehicle result;
            if (command.change() instanceof Edit edit) {
                if (edit.purchaseDate() != null && edit.purchaseDate().isAfter(LocalDate.now(ZoneOffset.UTC))) {
                    throw new Failure("INVALID_CONTENT", "Purchase date cannot be in the future");
                }
                result = current.edit(edit);
            } else if (command.change() instanceof Retirement retirement) {
                result = current.retire(retirement, store.activity(current.id()));
            } else if (command.change() instanceof Withdrawal withdrawal) {
                result = current.withdraw(store.activity(current.id()));
                if (!store.startWithdrawal(current.id(), withdrawal.workOrderId())) {
                    throw new Failure("CONFLICT", "Work order was already used");
                }
            } else if (command.change() instanceof ReturnToService confirmation) {
                result = current.returnToService(confirmation, store.activity(current.id()));
                store.finishWithdrawal(current.id(), confirmation.workOrderId());
            } else {
                throw new IllegalArgumentException("Unknown inventory change");
            }
            if (!result.equals(current)) {
                store.updateVehicle(result);
                store.append(ChangeRecord.inventory(command, current, result));
            }
            store.recordChange(command, result);
            return result;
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
    public List<VehicleHistory.Entry> history(UUID vehicleId, long after, int limit) {
        if (limit < 1 || limit > 100 || after < -1) throw new Failure("BAD_REQUEST", "Invalid history range");
        vehicle(vehicleId);
        return store.history(vehicleId, after, limit + 1);
    }

    @Override
    public Vehicle vehicle(UUID vehicleId) {
        return store.findVehicle(vehicleId).orElseThrow(FleetService::missingVehicle);
    }

    @Override
    public Assignment assignment(UUID operationId, String actor) {
        Assignment result = store.findAssignment(operationId)
                .orElseThrow(() -> new Failure("NOT_FOUND", "Assignment not found"));
        result.requireHolder(actor);
        return result;
    }

    @Override
    public Result<Assignment> claim(UUID operationId, UUID vehicleId, String actor) {
        return store.atomic(() -> {
            store.lockOperation(operationId);
            var existing = store.findAssignment(operationId);
            if (existing.isPresent()) {
                Assignment previous = existing.get();
                previous.requireHolder(actor);
                previous.requireVehicle(vehicleId);
                return new Result<>(previous, false);
            }
            Vehicle vehicle = store.lockVehicle(vehicleId).orElseThrow(FleetService::missingVehicle);
            Vehicle assigned = vehicle.assign();
            Assignment assignment = new Assignment(operationId, vehicleId, null, actor);
            store.insertAssignment(assignment);
            store.updateVehicle(assigned);
            store.append(new ChangeRecord("VehicleAssigned", vehicle, assigned, operationId, null, actor, null));
            return new Result<>(assignment, true);
        });
    }

    @Override
    public Assignment release(UUID operationId, String actor) {
        return store.atomic(() -> {
            store.lockOperation(operationId);
            Assignment current = assignment(operationId, actor);
            // A completed operation must never touch a later claim on the same vehicle.
            if (current.released()) return current;
            Vehicle vehicle = store.lockVehicle(current.vehicleId()).orElseThrow(FleetService::missingVehicle);
            Vehicle next = vehicle.release();
            Assignment released = store.markReleased(operationId);
            store.updateVehicle(next);
            UUID order = vehicle.pendingWithdrawal() ? store.activity(vehicle.id()).workOrderId() : null;
            store.append(new ChangeRecord("VehicleReleased", vehicle, next, operationId, order, actor, null));
            return released;
        });
    }

    private static Failure missingVehicle() {
        return new Failure("NOT_FOUND", "Vehicle not found");
    }
}
