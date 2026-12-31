package com.urbanmove.fleet.domain;

import com.urbanmove.fleet.domain.Fleet.Assignment;
import com.urbanmove.fleet.domain.Fleet.Failure;
import com.urbanmove.fleet.domain.Fleet.Vehicle;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * F11 decision model. Call under the shared assignment/vehicle transaction lock.
 * Persistence, global binding uniqueness, scope checks and release-key receipts
 * belong to the application/adapters; this class does not provide those guarantees.
 */
public final class AssignmentControl {
    public static final String RESERVATIONS = "service:reservations";
    public static final String RENTALS = "service:rentals";

    public enum Phase { PREPARED, TRANSFERRED, ABORTED }
    public enum Outcome { OPENED, NOT_OPENED_FINAL }

    public record Binding(UUID handoffId, UUID reservationId, UUID rideId, UUID openingOperationId) {
        public Binding {
            required(handoffId, "handoffId");
            required(reservationId, "reservationId");
            required(rideId, "rideId");
            required(openingOperationId, "openingOperationId");
        }
    }

    /** Domain precondition, not an HTTP ETag parser. */
    public record Expected(UUID operationId, long version) {
        public Expected {
            required(operationId, "operationId");
            if (version < 0) throw new Failure("BAD_REQUEST", "Negative control version");
        }
    }

    /** Immutable historical receipt; never use a replayed PREPARED receipt as live authority. */
    public record Receipt(UUID operationId, UUID vehicleId, Binding binding, Phase phase,
                          long controlVersion, Instant recordedAt) { }

    public record Decision(AssignmentControl control, Receipt receipt, boolean changed) { }
    public record Release(AssignmentControl control, Vehicle vehicle, boolean changed) { }

    private final Assignment assignment;
    private final long version;
    private final Receipt preparation;
    private final Expected preparationExpected;
    private final Receipt terminal;
    private final Expected terminalExpected;

    private AssignmentControl(Assignment assignment, long version, Receipt preparation,
                              Expected preparationExpected, Receipt terminal, Expected terminalExpected) {
        this.assignment = assignment;
        this.version = version;
        this.preparation = preparation;
        this.preparationExpected = preparationExpected;
        this.terminal = terminal;
        this.terminalExpected = terminalExpected;
    }

    /** A newly claimed assignment starts at control version zero. Legacy migration is separate. */
    public static AssignmentControl claimed(Assignment assignment) {
        required(assignment, "assignment");
        required(assignment.operationId(), "operationId");
        required(assignment.vehicleId(), "vehicleId");
        assignment.requireHolder(RESERVATIONS);
        if (assignment.released()) throw conflict("Cannot initialize control for a released assignment");
        return new AssignmentControl(assignment, 0, null, null, null, null);
    }

    /** Restore only histories reachable through the F11 transitions. */
    public static AssignmentControl restore(Assignment current, long version, Receipt first, Receipt last) {
        long transitions = version - (current.released() ? 1 : 0);
        if (transitions == 0 && first == null && last == null) {
            current.requireHolder(RESERVATIONS);
            return new AssignmentControl(current, version, null, null, null, null);
        }
        if (first == null || first.phase() != Phase.PREPARED || first.controlVersion() != 1
                || !current.operationId().equals(first.operationId()) || !current.vehicleId().equals(first.vehicleId())
                || first.binding() == null || first.recordedAt() == null) {
            throw conflict("Missing or inconsistent preparation receipt");
        }
        if (last == null) {
            if (transitions != 1 || current.released()) throw conflict("Unresolved handoff state");
            current.requireHolder(RESERVATIONS);
        } else {
            if (transitions != 2 || last.controlVersion() != 2 || !first.binding().equals(last.binding())
                    || !current.operationId().equals(last.operationId()) || !current.vehicleId().equals(last.vehicleId())
                    || last.recordedAt() == null || (last.phase() != Phase.TRANSFERRED && last.phase() != Phase.ABORTED)) {
                throw conflict("Inconsistent terminal receipt");
            }
            current.requireHolder(last.phase() == Phase.TRANSFERRED ? RENTALS : RESERVATIONS);
        }
        return new AssignmentControl(current, version, first, new Expected(current.operationId(), 0),
                last, last == null ? null : new Expected(current.operationId(), 1));
    }

    public Receipt latestReceipt() { return terminal == null ? preparation : terminal; }

    public Assignment assignment() { return assignment; }
    public long controlVersion() { return version; }
    public Expected expected() { return new Expected(assignment.operationId(), version); }

    public AssignmentControl read(String actor) {
        assignment.requireHolder(actor);
        return this;
    }

    public Receipt handoff(UUID handoffId, String actor) {
        requireParticipant(actor);
        requireHandoff(handoffId);
        return latestReceipt();
    }

    public Decision prepare(String actor, Expected expected, Binding binding, Vehicle vehicle,
                            boolean inRelocation, Instant now) {
        requireActor(actor, RESERVATIONS);
        required(expected, "expected");
        required(binding, "binding");
        required(now, "now");
        if (assignment.operationId().equals(binding.handoffId())) {
            throw conflict("Handoff and assignment identifiers must differ");
        }
        if (preparation != null) {
            if (!preparation.binding().equals(binding) || !preparationExpected.equals(expected)) {
                throw conflict("Handoff identity reused with different input or precondition");
            }
            return new Decision(this, preparation, false);
        }
        assignment.requireHolder(actor);
        if (assignment.released()) throw conflict("Released assignment cannot prepare a handoff");
        requireVersion(expected);
        requireVehicle(vehicle);
        if (!"ASSIGNED".equals(vehicle.status()) || vehicle.pendingWithdrawal() || inRelocation) {
            throw conflict("Vehicle is not eligible for opening authorization");
        }
        Receipt receipt = new Receipt(assignment.operationId(), assignment.vehicleId(), binding,
                Phase.PREPARED, version + 1, now);
        var next = new AssignmentControl(assignment, version + 1, receipt, expected, null, null);
        return new Decision(next, receipt, true);
    }

    /** Rentals may assert only a conclusive opening result, never a timeout or unknown outcome. */
    public Decision resolve(String actor, UUID handoffId, Expected expected, UUID openingOperationId,
                            Outcome outcome, Instant now) {
        requireActor(actor, RENTALS);
        required(expected, "expected");
        required(openingOperationId, "openingOperationId");
        required(outcome, "outcome");
        required(now, "now");
        requireHandoff(handoffId);
        if (!preparation.binding().openingOperationId().equals(openingOperationId)) {
            throw conflict("Opening operation differs from the prepared intent");
        }
        Phase phase = outcome == Outcome.OPENED ? Phase.TRANSFERRED : Phase.ABORTED;
        if (terminal != null) {
            if (terminal.phase() != phase || !terminalExpected.equals(expected)) {
                throw conflict("Contradictory terminal command or precondition");
            }
            return new Decision(this, terminal, false);
        }
        assignment.requireHolder(RESERVATIONS);
        if (assignment.released()) throw conflict("Released assignment cannot transfer");
        requireVersion(expected);
        Assignment nextAssignment = phase == Phase.TRANSFERRED
                ? new Assignment(assignment.operationId(), assignment.vehicleId(), null, RENTALS) : assignment;
        Receipt receipt = new Receipt(assignment.operationId(), assignment.vehicleId(), preparation.binding(),
                phase, version + 1, now);
        var next = new AssignmentControl(nextAssignment, version + 1, preparation, preparationExpected,
                receipt, expected);
        return new Decision(next, receipt, true);
    }

    /**
     * First execution (or a new release key). Successful same-key replay must be
     * resolved by a durable application receipt BEFORE invoking this decision.
     */
    public Release release(String actor, Expected expected, Vehicle vehicle, Instant now) {
        assignment.requireHolder(actor);
        required(expected, "expected");
        required(now, "now");
        if (preparation != null && terminal == null) {
            throw conflict("Prepared opening intent prevents release until conclusive resolution");
        }
        requireVersion(expected);
        // A terminal assignment never reads or mutates a vehicle's later assignment.
        if (assignment.released()) return new Release(this, vehicle, false);
        requireVehicle(vehicle);
        Vehicle nextVehicle = vehicle.release();
        Assignment nextAssignment = new Assignment(assignment.operationId(), assignment.vehicleId(), now,
                assignment.holder());
        var next = new AssignmentControl(nextAssignment, version + 1, preparation, preparationExpected,
                terminal, terminalExpected);
        return new Release(next, nextVehicle, true);
    }

    private void requireHandoff(UUID handoffId) {
        required(handoffId, "handoffId");
        if (preparation == null || !preparation.binding().handoffId().equals(handoffId)) {
            throw new Failure("NOT_FOUND", "Handoff not found");
        }
    }

    private void requireVersion(Expected expected) {
        if (!assignment.operationId().equals(expected.operationId()) || version != expected.version()) {
            throw new Failure("STALE_VERSION", "Read current assignment control before a new command");
        }
    }

    private void requireVehicle(Vehicle vehicle) {
        required(vehicle, "vehicle");
        if (!assignment.vehicleId().equals(vehicle.id())) throw conflict("Assignment belongs to another vehicle");
    }

    private static void requireParticipant(String actor) {
        if (!Objects.equals(actor, RESERVATIONS) && !Objects.equals(actor, RENTALS)) {
            throw new Failure("FORBIDDEN", "Caller is not a handoff participant");
        }
    }

    private static void requireActor(String actor, String required) {
        if (!Objects.equals(actor, required)) throw new Failure("FORBIDDEN", "Wrong service for this command");
    }

    private static void required(Object value, String name) {
        if (value == null) throw new Failure("BAD_REQUEST", name + " is required");
    }

    private static Failure conflict(String message) { return new Failure("CONFLICT", message); }
}
