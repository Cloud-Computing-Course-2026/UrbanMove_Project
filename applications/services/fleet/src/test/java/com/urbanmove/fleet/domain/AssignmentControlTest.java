package com.urbanmove.fleet.domain;

import static com.urbanmove.fleet.domain.AssignmentControl.*;
import static org.assertj.core.api.Assertions.*;

import com.urbanmove.fleet.domain.Fleet.*;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Pure decision tests; not evidence of database concurrency, persistence or device fencing. */
class AssignmentControlTest {
    private final UUID operation = UUID.randomUUID();
    private final UUID vehicleId = UUID.randomUUID();
    private final Binding binding = new Binding(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    private final Instant now = Instant.parse("2026-12-29T12:00:00Z");
    private final Vehicle vehicle = new Vehicle(vehicleId, VehicleType.BICYCLE, "ASSIGNED", 9);

    private AssignmentControl claimed() {
        return AssignmentControl.claimed(new Assignment(operation, vehicleId, null, RESERVATIONS));
    }

    private Decision prepared() {
        var original = claimed();
        return original.prepare(RESERVATIONS, original.expected(), binding, vehicle, false, now);
    }

    private Decision resolve(AssignmentControl control, Outcome outcome) {
        return control.resolve(RENTALS, binding.handoffId(), control.expected(), binding.openingOperationId(), outcome, now.plusSeconds(1));
    }

    private void fails(String code, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(Failure.class, failure -> assertThat(failure.code()).isEqualTo(code));
    }

    @Test
    void unpreparedAssignmentHasNoHandoffToReadOrResolve() {
        var initial = claimed();
        fails("NOT_FOUND", () -> initial.handoff(binding.handoffId(), RESERVATIONS));
        fails("NOT_FOUND", () -> resolve(initial, Outcome.OPENED));
    }

    @Test
    void restoreRejectsMissingTransitionsAndReleaseDuringPreparation() {
        var first = prepared();
        var last = resolve(first.control(), Outcome.OPENED);
        var active = first.control().assignment();
        var transferred = last.control().assignment();
        var released = new Assignment(operation, vehicleId, now.plusSeconds(1), RESERVATIONS);
        fails("CONFLICT", () -> restore(active, 0, first.receipt(), null));
        fails("CONFLICT", () -> restore(active, 0, null, last.receipt()));
        fails("CONFLICT", () -> restore(transferred, 2, null, last.receipt()));
        fails("CONFLICT", () -> restore(released, 2, first.receipt(), null));
        fails("CONFLICT", () -> restore(transferred, 1, first.receipt(), last.receipt()));
    }

    @Test
    void restoreRejectsForeignOrIncompletePreparationReceipts() {
        var active = claimed().assignment();
        for (Receipt invalid : java.util.List.of(
                new Receipt(operation, vehicleId, binding, Phase.ABORTED, 1, now),
                new Receipt(operation, vehicleId, binding, Phase.PREPARED, 2, now),
                new Receipt(UUID.randomUUID(), vehicleId, binding, Phase.PREPARED, 1, now),
                new Receipt(operation, UUID.randomUUID(), binding, Phase.PREPARED, 1, now),
                new Receipt(operation, vehicleId, null, Phase.PREPARED, 1, now),
                new Receipt(operation, vehicleId, binding, Phase.PREPARED, 1, null))) {
            fails("CONFLICT", () -> restore(active, 1, invalid, null));
        }
    }

    @Test
    void restoreRequiresTerminalReceiptForTheSameVehicleOperationAndRide() {
        var first = prepared();
        var transferred = resolve(first.control(), Outcome.OPENED).control().assignment();
        var otherRide = new Binding(binding.handoffId(), binding.reservationId(), UUID.randomUUID(), binding.openingOperationId());
        var end = now.plusSeconds(1);
        for (Receipt invalid : java.util.List.of(
                new Receipt(operation, vehicleId, binding, Phase.TRANSFERRED, 1, end),
                new Receipt(operation, vehicleId, otherRide, Phase.TRANSFERRED, 2, end),
                new Receipt(UUID.randomUUID(), vehicleId, binding, Phase.TRANSFERRED, 2, end),
                new Receipt(operation, UUID.randomUUID(), binding, Phase.TRANSFERRED, 2, end),
                new Receipt(operation, vehicleId, binding, Phase.TRANSFERRED, 2, null),
                new Receipt(operation, vehicleId, binding, Phase.PREPARED, 2, end))) {
            fails("CONFLICT", () -> restore(transferred, 2, first.receipt(), invalid));
        }
    }

    @Test
    void transferPreservesActiveAssignmentAndVehicleUntilExplicitRelease() {
        var first = prepared();
        var complete = resolve(first.control(), Outcome.OPENED);
        assertThat(first.changed()).isTrue();
        assertThat(first.receipt().phase()).isEqualTo(Phase.PREPARED);
        assertThat(first.control().controlVersion()).isEqualTo(1);
        assertThat(complete.changed()).isTrue();
        assertThat(complete.control().controlVersion()).isEqualTo(2);
        assertThat(complete.control().assignment()).isEqualTo(new Assignment(operation, vehicleId, null, RENTALS));
        assertThat(vehicle.status()).isEqualTo("ASSIGNED");
        assertThat(vehicle.version()).isEqualTo(9);
        var released = complete.control().release(RENTALS, complete.control().expected(), vehicle, now.plusSeconds(2));
        assertThat(released.control().assignment().status()).isEqualTo("RELEASED");
        assertThat(released.control().controlVersion()).isEqualTo(3);
        assertThat(released.vehicle().status()).isEqualTo("AVAILABLE");
        assertThat(released.vehicle().version()).isEqualTo(10);
    }

    @Test
    void preparedCannotExpireOrReleaseOnTimeAlone() {
        var control = prepared().control();
        fails("CONFLICT", () -> control.release(RESERVATIONS, control.expected(), vehicle, now.plusSeconds(315360000)));
        fails("FORBIDDEN", () -> control.release(RENTALS, control.expected(), vehicle, now));
        assertThat(control.assignment().released()).isFalse();
        assertThat(control.handoff(binding.handoffId(), RENTALS).phase()).isEqualTo(Phase.PREPARED);
    }

    @Test
    void formerHolderCannotReleaseOrReadTransferredAssignmentButCanReadReceipt() {
        var control = resolve(prepared().control(), Outcome.OPENED).control();
        fails("FORBIDDEN", () -> control.release(RESERVATIONS, control.expected(), vehicle, now));
        fails("FORBIDDEN", () -> control.read(RESERVATIONS));
        assertThat(control.read(RENTALS)).isSameAs(control);
        assertThat(control.handoff(binding.handoffId(), RESERVATIONS).phase()).isEqualTo(Phase.TRANSFERRED);
    }

    @Test
    void abortRetainsExclusionAndRequiresFreshVersionForDeliberateRelease() {
        var prepared = prepared().control();
        var aborted = resolve(prepared, Outcome.NOT_OPENED_FINAL).control();
        assertThat(aborted.assignment().holder()).isEqualTo(RESERVATIONS);
        assertThat(aborted.assignment().released()).isFalse();
        fails("STALE_VERSION", () -> aborted.release(RESERVATIONS, prepared.expected(), vehicle, now));
        assertThat(aborted.release(RESERVATIONS, aborted.expected(), vehicle, now).vehicle().status()).isEqualTo("AVAILABLE");
    }

    @Test
    void originalReceiptsReplayAfterTransferAndReleaseWithoutReopening() {
        var initial = claimed();
        var prepare = initial.prepare(RESERVATIONS, initial.expected(), binding, vehicle, false, now);
        var complete = resolve(prepare.control(), Outcome.OPENED);
        var released = complete.control().release(RENTALS, complete.control().expected(), vehicle, now.plusSeconds(2)).control();
        var replayPrepare = released.prepare(RESERVATIONS, initial.expected(), binding, vehicle, true, now.plusSeconds(100));
        var replayComplete = released.resolve(RENTALS, binding.handoffId(), prepare.control().expected(), binding.openingOperationId(), Outcome.OPENED, now.plusSeconds(100));
        assertThat(replayPrepare.receipt()).isEqualTo(prepare.receipt());
        assertThat(replayComplete.receipt()).isEqualTo(complete.receipt());
        assertThat(replayPrepare.changed()).isFalse();
        assertThat(replayComplete.changed()).isFalse();
        assertThat(replayComplete.control()).isSameAs(released);
        assertThat(released.handoff(binding.handoffId(), RESERVATIONS)).isEqualTo(complete.receipt());
        assertThat(released.controlVersion()).isEqualTo(3);
    }

    @Test
    void changedBindingOrPreconditionCannotReusePreparationReceipt() {
        var control = prepared().control();
        var changed = new Binding(binding.handoffId(), UUID.randomUUID(), binding.rideId(), binding.openingOperationId());
        fails("CONFLICT", () -> control.prepare(RESERVATIONS, new Expected(operation, 0), changed, vehicle, false, now));
        fails("CONFLICT", () -> control.prepare(RESERVATIONS, control.expected(), binding, vehicle, false, now));
        var other = new Binding(UUID.randomUUID(), binding.reservationId(), binding.rideId(), binding.openingOperationId());
        fails("CONFLICT", () -> control.prepare(RESERVATIONS, new Expected(operation, 0), other, vehicle, false, now));
    }

    @Test
    void terminalOutcomesCannotContradictEachOtherOrReuseChangedPrecondition() {
        for (Outcome outcome : Outcome.values()) {
            var prepared = prepared().control();
            var terminal = resolve(prepared, outcome).control();
            Outcome opposite = outcome == Outcome.OPENED ? Outcome.NOT_OPENED_FINAL : Outcome.OPENED;
            fails("CONFLICT", () -> terminal.resolve(RENTALS, binding.handoffId(), prepared.expected(), binding.openingOperationId(), opposite, now));
            fails("CONFLICT", () -> terminal.resolve(RENTALS, binding.handoffId(), terminal.expected(), binding.openingOperationId(), outcome, now));
        }
    }

    @Test
    void newCommandsRejectStaleOrForeignOperationVersions() {
        var initial = claimed();
        fails("STALE_VERSION", () -> initial.prepare(RESERVATIONS, new Expected(operation, 1), binding, vehicle, false, now));
        fails("STALE_VERSION", () -> initial.prepare(RESERVATIONS, new Expected(UUID.randomUUID(), 0), binding, vehicle, false, now));
        var prepared = prepared().control();
        fails("STALE_VERSION", () -> prepared.resolve(RENTALS, binding.handoffId(), initial.expected(), binding.openingOperationId(), Outcome.OPENED, now));
        fails("CONFLICT", () -> prepared.resolve(RENTALS, binding.handoffId(), prepared.expected(), UUID.randomUUID(), Outcome.OPENED, now));
    }

    @Test
    void preparationRejectsWithdrawalRelocationWrongVehicleAndUnavailableState() {
        var initial = claimed();
        var withdrawal = vehicle.withdraw(new Activity(true, false, null, null));
        fails("CONFLICT", () -> initial.prepare(RESERVATIONS, initial.expected(), binding, withdrawal, false, now));
        fails("CONFLICT", () -> initial.prepare(RESERVATIONS, initial.expected(), binding, vehicle, true, now));
        fails("CONFLICT", () -> initial.prepare(RESERVATIONS, initial.expected(), binding, new Vehicle(UUID.randomUUID(), VehicleType.BICYCLE, "ASSIGNED", 1), false, now));
        fails("CONFLICT", () -> initial.prepare(RESERVATIONS, initial.expected(), binding, new Vehicle(vehicleId, VehicleType.BICYCLE, "RETIRED", 1), false, now));
    }

    @Test
    void withdrawalAfterPreparationDoesNotPreventTransferAndReleaseGoesDirectlyWithdrawn() {
        var prepared = prepared().control();
        var withdrawal = vehicle.withdraw(new Activity(true, false, null, null));
        var complete = resolve(prepared, Outcome.OPENED).control();
        var release = complete.release(RENTALS, complete.expected(), withdrawal, now);
        assertThat(release.vehicle().status()).isEqualTo("WITHDRAWN");
        assertThat(release.vehicle().pendingWithdrawal()).isFalse();
    }

    @Test
    void releasedOperationCannotBePreparedOrTouchLaterVehicleAssignment() {
        var initial = claimed();
        var released = initial.release(RESERVATIONS, initial.expected(), vehicle, now).control();
        var laterVehicle = new Vehicle(vehicleId, VehicleType.BICYCLE, "ASSIGNED", 500);
        var repeated = released.release(RESERVATIONS, released.expected(), laterVehicle, now.plusSeconds(100));
        assertThat(repeated.changed()).isFalse();
        assertThat(repeated.vehicle()).isSameAs(laterVehicle);
        assertThat(repeated.control()).isSameAs(released);
        fails("CONFLICT", () -> released.prepare(RESERVATIONS, released.expected(), binding, laterVehicle, false, now));
    }

    @Test
    void domainRejectsWrongActorsButTokenScopeValidationRemainsAdapterResponsibility() {
        var initial = claimed();
        fails("FORBIDDEN", () -> initial.prepare(RENTALS, initial.expected(), binding, vehicle, false, now));
        var prepared = prepared().control();
        fails("FORBIDDEN", () -> prepared.resolve(RESERVATIONS, binding.handoffId(), prepared.expected(), binding.openingOperationId(), Outcome.OPENED, now));
        fails("FORBIDDEN", () -> prepared.handoff(binding.handoffId(), "user:someone"));
        fails("NOT_FOUND", () -> prepared.handoff(UUID.randomUUID(), RENTALS));
    }

    @Test
    void requiredInputsAndInvalidInitializationAreRejected() {
        fails("BAD_REQUEST", () -> new Binding(null, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));
        fails("BAD_REQUEST", () -> new Expected(operation, -1));
        fails("BAD_REQUEST", () -> AssignmentControl.claimed(null));
        fails("FORBIDDEN", () -> AssignmentControl.claimed(new Assignment(operation, vehicleId, null, RENTALS)));
        fails("CONFLICT", () -> AssignmentControl.claimed(new Assignment(operation, vehicleId, now, RESERVATIONS)));
        var prepared = prepared().control();
        fails("BAD_REQUEST", () -> prepared.resolve(RENTALS, binding.handoffId(), prepared.expected(), binding.openingOperationId(), null, now));
    }
}
