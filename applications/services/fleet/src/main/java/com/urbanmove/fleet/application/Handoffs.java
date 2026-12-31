package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.AssignmentControl;
import com.urbanmove.fleet.domain.AssignmentControl.*;
import com.urbanmove.fleet.domain.Fleet.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.function.Function;

public final class Handoffs {
    private final FleetOperations operations;
    private final FleetStore fleet;
    private final HandoffStore controls;

    public Handoffs(FleetStore fleet, HandoffStore controls, FleetOperations operations) {
        this.operations = operations;
        this.fleet = fleet;
        this.controls = controls;
    }

    private <T> T locked(UUID op, Function<AssignmentControl, T> action) {
        return fleet.atomic(() -> {
            fleet.lockOperation(op);
            return action.apply(controls.load(op));
        });
    }

    private Vehicle vehicle(AssignmentControl control) {
        return fleet.lockVehicle(control.assignment().vehicleId())
                .orElseThrow(() -> new Failure("NOT_FOUND", "Missing vehicle"));
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    /** Keep the existing claim lock until we have the matching control snapshot. */
    public Result<AssignmentControl> claim(UUID op, UUID vehicleId, String actor) {
        if (!AssignmentControl.RESERVATIONS.equals(actor)) throw new Failure("FORBIDDEN", "Reservations required");
        return fleet.atomic(() -> {
            var result = operations.claim(op, vehicleId, actor);
            return new Result<>(controls.load(op).read(actor), result.created());
        });
    }

    public AssignmentControl read(UUID op, String actor) {
        return locked(op, control -> control.read(actor));
    }

    public Receipt handoff(UUID op, UUID id, String actor) {
        return locked(op, control -> control.handoff(id, actor));
    }

    public Decision prepare(UUID op, String actor, Expected expected, Binding binding) {
        return locked(op, control -> {
            Vehicle current = vehicle(control);
            Decision result = control.prepare(actor, expected, binding, current,
                    fleet.activity(current.id()).inTransfer(), now());
            if (result.changed()) controls.record(result, actor);
            return result;
        });
    }

    public Decision resolve(UUID op, String actor, UUID id, Expected expected, UUID opening, Outcome outcome) {
        return locked(op, control -> {
            vehicle(control);
            Decision result = control.resolve(actor, id, expected, opening, outcome, now());
            if (result.changed()) controls.record(result, actor);
            return result;
        });
    }

    public AssignmentControl release(UUID op, String actor, Expected expected, UUID key) {
        if (key == null || expected == null) throw new Failure("BAD_REQUEST", "Release key and version required");
        return locked(op, control -> {
            var previous = controls.releaseReceipt(actor, key);
            if (previous.isPresent()) {
                var receipt = previous.get();
                if (!receipt.expected().equals(expected) || !op.equals(expected.operationId())
                        || !control.assignment().released() || control.controlVersion() != receipt.resultVersion()) {
                    throw new Failure("CONFLICT", "Release key used for a different request");
                }
                return control.read(actor);
            }
            Vehicle current = control.assignment().released() ? null : vehicle(control);
            Release result = control.release(actor, expected, current, now());
            controls.recordRelease(actor, key, expected, result);
            if (result.changed()) {
                fleet.updateVehicle(result.vehicle());
                UUID order = current.pendingWithdrawal() ? fleet.activity(current.id()).workOrderId() : null;
                fleet.append(new VehicleHistory.ChangeRecord("VehicleReleased", current, result.vehicle(),
                        op, order, actor, null));
            }
            return result.control();
        });
    }
}
