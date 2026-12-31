package com.urbanmove.fleet;

import static com.urbanmove.fleet.domain.AssignmentControl.*;
import static java.util.UUID.randomUUID;
import static org.assertj.core.api.Assertions.*;

import com.urbanmove.fleet.application.FleetOperations;
import com.urbanmove.fleet.application.Handoffs;
import com.urbanmove.fleet.application.InventoryCommand;
import com.urbanmove.fleet.domain.Fleet.*;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Separate committed transactions against disposable PostgreSQL. No device or HTTP simulation. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "FLEET_TEST_DB_URL", matches = ".+")
class FleetHandoffPersistenceTest {
    @Autowired FleetOperations fleet;
    @Autowired Handoffs handoffs;
    @Autowired JdbcTemplate db;
    final UUID vehicle = randomUUID(), op = randomUUID();
    final Expected initial = new Expected(op, 0), prepared = new Expected(op, 1);
    final Binding binding = new Binding(randomUUID(), randomUUID(), randomUUID(), randomUUID());

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        FleetIntegrationTest.database(registry);
    }

    @BeforeEach
    void claim() {
        db.execute("TRUNCATE assignments, assets, fleet_operations CASCADE");
        fleet.register(vehicle, VehicleType.BICYCLE);
        fleet.claim(op, vehicle, RESERVATIONS);
    }

    Decision prepare() {
        return handoffs.prepare(op, RESERVATIONS, initial, binding);
    }

    Decision resolve(Outcome outcome) {
        return handoffs.resolve(op, RENTALS, binding.handoffId(), prepared, binding.openingOperationId(), outcome);
    }

    void rejected(String code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(Failure.class,
                failure -> assertThat(failure.code()).isEqualTo(code));
    }

    void verifyTransitions(int count) {
        assertThat(db.queryForObject("SELECT count(*) FROM handoff_receipts WHERE operation_id=?", Integer.class, op))
                .isEqualTo(count);
        assertThat(db.queryForObject("SELECT count(*) FROM fleet_outbox WHERE handoff_operation_id=?", Integer.class, op))
                .isEqualTo(count);
        assertThat(db.queryForObject("""
                SELECT count(*) FROM fleet_outbox WHERE handoff_operation_id=?
                  AND routing_key='urbanmove.fleet.AssignmentHandoffChanged.v1'
                  AND payload->>'subject'=handoff_operation_id::text AND payload->>'correlationid'=?
                  AND payload->'data'->>'controlVersion'=control_version::text
                  AND payload->>'id'=event_id::text
                """, Integer.class, op, binding.handoffId().toString())).isEqualTo(count);
    }

    @Test
    void committedReceiptsSurviveTransferReleaseAndReassignment() {
        var first = prepare().receipt();
        rejected("CONFLICT", () -> handoffs.release(op, RESERVATIONS, initial, randomUUID()));
        rejected("CONFLICT", () -> fleet.release(op, RESERVATIONS));
        var transfer = resolve(Outcome.OPENED).receipt();
        rejected("FORBIDDEN", () -> handoffs.release(op, RESERVATIONS, prepared, randomUUID()));
        assertThat(handoffs.read(op, RENTALS).assignment().vehicleId()).isEqualTo(vehicle);
        assertThat(fleet.vehicle(vehicle).version()).isOne();
        UUID key = randomUUID();
        Expected current = new Expected(op, 2);
        var released = handoffs.release(op, RENTALS, current, key);
        assertThat(released.controlVersion()).isEqualTo(3);
        UUID later = randomUUID();
        fleet.claim(later, vehicle, RESERVATIONS);
        assertThat(handoffs.release(op, RENTALS, current, key).assignment()).isEqualTo(released.assignment());
        rejected("CONFLICT", () -> handoffs.release(op, RENTALS, released.expected(), key));
        assertThat(prepare().receipt()).isEqualTo(first);
        assertThat(resolve(Outcome.OPENED).receipt()).isEqualTo(transfer);
        assertThat(handoffs.handoff(op, binding.handoffId(), RESERVATIONS)).isEqualTo(transfer);
        assertThat(fleet.assignment(later, RESERVATIONS).released()).isFalse();
        assertThat(fleet.vehicle(vehicle).version()).isEqualTo(3);
        verifyTransitions(2);
    }

    @Test
    void freshReleaseKeyAfterReassignmentDoesNotRepeatEffects() {
        prepare();
        resolve(Outcome.OPENED);
        var released = handoffs.release(op, RENTALS, new Expected(op, 2), randomUUID());
        UUID later = randomUUID();
        fleet.claim(later, vehicle, RESERVATIONS);
        var current = fleet.vehicle(vehicle);
        var history = fleet.history(vehicle, -1, 100);
        String countEvents = "SELECT count(*) FROM fleet_outbox";
        var events = db.queryForObject(countEvents, Long.class);

        rejected("STALE_VERSION", () -> handoffs.release(op, RENTALS, new Expected(op, 2), randomUUID()));
        var repeated = handoffs.release(op, RENTALS, released.expected(), randomUUID());

        assertThat(repeated.assignment()).isEqualTo(released.assignment());
        assertThat(repeated.expected()).isEqualTo(released.expected());
        assertThat(fleet.assignment(later, RESERVATIONS).released()).isFalse();
        assertThat(fleet.vehicle(vehicle)).isEqualTo(current);
        assertThat(fleet.history(vehicle, -1, 100)).isEqualTo(history);
        assertThat(db.queryForObject(countEvents, Long.class)).isEqualTo(events);
    }

    @Test
    void releaseKeyCannotBeReusedForAnotherAssignmentWithTheOriginalVersion() {
        UUID key = randomUUID();
        handoffs.release(op, RESERVATIONS, initial, key);
        UUID later = randomUUID();
        fleet.claim(later, vehicle, RESERVATIONS);

        rejected("CONFLICT", () -> handoffs.release(later, RESERVATIONS, initial, key));
        assertThat(fleet.assignment(later, RESERVATIONS).released()).isFalse();
    }

    @Test
    void invalidRequestsLeaveTheClaimUntouched() {
        rejected("FORBIDDEN", () -> handoffs.claim(randomUUID(), vehicle, RENTALS));
        rejected("FORBIDDEN", () -> handoffs.prepare(op, RENTALS, initial, binding));
        rejected("BAD_REQUEST", () -> handoffs.release(op, RESERVATIONS, initial, null));
        rejected("BAD_REQUEST", () -> handoffs.release(op, RESERVATIONS, null, randomUUID()));
        assertThat(handoffs.read(op, RESERVATIONS).expected()).isEqualTo(initial);
        verifyTransitions(0);
    }

    @Test
    void abortRequiresFreshReleaseIntentAndCannotBecomeTransfer() {
        prepare();
        var aborted = resolve(Outcome.NOT_OPENED_FINAL);
        assertThat(aborted.control().assignment().holder()).isEqualTo(RESERVATIONS);
        rejected("CONFLICT", () -> resolve(Outcome.OPENED));
        rejected("STALE_VERSION", () -> handoffs.release(op, RESERVATIONS, prepared, randomUUID()));
        assertThat(fleet.vehicle(vehicle).status()).isEqualTo("ASSIGNED");
        handoffs.release(op, RESERVATIONS, aborted.control().expected(), randomUUID());
        assertThat(fleet.vehicle(vehicle).status()).isEqualTo("AVAILABLE");
        verifyTransitions(2);
    }

    @Test
    void eachBoundIdentifierIsUniqueAcrossAssignments() {
        prepare();
        UUID other = randomUUID(), otherVehicle = randomUUID();
        fleet.register(otherVehicle, VehicleType.SCOOTER);
        fleet.claim(other, otherVehicle, RESERVATIONS);
        for (var duplicate : new Binding[]{
                new Binding(binding.handoffId(), randomUUID(), randomUUID(), randomUUID()),
                new Binding(randomUUID(), binding.reservationId(), randomUUID(), randomUUID()),
                new Binding(randomUUID(), randomUUID(), binding.rideId(), randomUUID()),
                new Binding(randomUUID(), randomUUID(), randomUUID(), binding.openingOperationId())}) {
            rejected("CONFLICT", () -> handoffs.prepare(other, RESERVATIONS, new Expected(other, 0), duplicate));
        }
        assertThat(handoffs.read(other, RESERVATIONS).controlVersion()).isZero();
        verifyTransitions(1);
    }

    @Test
    void deferredWithdrawalIsAppliedWithoutIntermediateAvailability() {
        prepare();
        withdraw();
        var transferred = resolve(Outcome.OPENED);
        handoffs.release(op, RENTALS, transferred.control().expected(), randomUUID());
        assertThat(fleet.vehicle(vehicle).status()).isEqualTo("WITHDRAWN");
        assertThat(db.queryForObject("SELECT count(*) FROM vehicle_history WHERE version>0 AND status='AVAILABLE'",
                Integer.class)).isZero();
    }

    @Test
    void priorWithdrawalPreventsPreparation() {
        withdraw();
        rejected("CONFLICT", this::prepare);
        verifyTransitions(0);
    }

    void withdraw() {
        fleet.changeInventory(new InventoryCommand("maintenance", randomUUID(), vehicle, vehicle, 1,
                new Withdrawal(randomUUID(), "Inspect brakes")));
    }

    @Test
    void outboxFailureRollsBackTransferAndKeepsReleaseFenced() {
        var first = prepare().receipt();
        db.execute("""
                ALTER TABLE fleet_outbox ADD CONSTRAINT test_reject_transfer
                CHECK (handoff_operation_id IS NULL OR control_version <> 2)
                """);
        try {
            assertThatThrownBy(() -> resolve(Outcome.OPENED)).hasStackTraceContaining("test_reject_transfer");
        } finally {
            db.execute("ALTER TABLE fleet_outbox DROP CONSTRAINT test_reject_transfer");
        }
        assertThat(handoffs.read(op, RESERVATIONS).expected()).isEqualTo(prepared);
        assertThat(handoffs.handoff(op, binding.handoffId(), RENTALS)).isEqualTo(first);
        rejected("CONFLICT", () -> handoffs.release(op, RESERVATIONS, prepared, randomUUID()));
        verifyTransitions(1);
        assertThat(resolve(Outcome.OPENED).changed()).isTrue();
        verifyTransitions(2);
    }

    @Test
    void releaseReceiptFailureRollsBackVehicleAndCannotFreeAnotherAssignment() {
        UUID key = randomUUID();
        db.execute("ALTER TABLE release_receipts ADD CONSTRAINT test_reject_release CHECK (false)");
        try {
            assertThatThrownBy(() -> handoffs.release(op, RESERVATIONS, initial, key))
                    .hasStackTraceContaining("test_reject_release");
        } finally {
            db.execute("ALTER TABLE release_receipts DROP CONSTRAINT test_reject_release");
        }
        assertThat(handoffs.read(op, RESERVATIONS).expected()).isEqualTo(initial);
        assertThat(fleet.vehicle(vehicle).status()).isEqualTo("ASSIGNED");
        assertThat(db.queryForObject("SELECT count(*) FROM vehicle_history WHERE operation='VehicleReleased'",
                Integer.class)).isZero();
        handoffs.release(op, RESERVATIONS, initial, key);
        UUID later = randomUUID();
        fleet.claim(later, vehicle, RESERVATIONS);
        rejected("CONFLICT", () -> handoffs.release(later, RESERVATIONS, new Expected(later, 0), key));
        assertThat(handoffs.read(later, RESERVATIONS).assignment().released()).isFalse();
    }

    @Test
    void assignmentIdCannotDoubleAsTheHandoffId() {
        var invalid = new Binding(op, binding.reservationId(), binding.rideId(), binding.openingOperationId());
        rejected("CONFLICT", () -> handoffs.prepare(op, RESERVATIONS, initial, invalid));
        verifyTransitions(0);
        assertThat(prepare().changed()).isTrue();
    }

    @Test
    void simultaneousReuseOfReleaseKeyRollsBackTheLosingAssignment() throws Exception {
        UUID other = randomUUID(), secondVehicle = randomUUID(), key = randomUUID();
        fleet.register(secondVehicle, VehicleType.SCOOTER);
        fleet.claim(other, secondVehicle, RESERVATIONS);
        race(() -> handoffs.release(op, RESERVATIONS, initial, key),
                () -> handoffs.release(other, RESERVATIONS, new Expected(other, 0), key));
        assertThat(db.queryForObject("SELECT count(*) FROM release_receipts", Integer.class)).isOne();
        assertThat(db.queryForObject("SELECT count(*) FROM assignments WHERE released_at IS NULL AND control_version = 0",
                Integer.class)).isOne();
        assertThat(db.queryForObject("SELECT count(*) FROM assets WHERE status='ASSIGNED'", Integer.class)).isOne();
    }

    @Test
    void releaseAndPrepareHaveExactlyOneWinner() throws Exception {
        race(this::prepare, () -> handoffs.release(op, RESERVATIONS, initial, randomUUID()));
        var control = handoffs.read(op, RESERVATIONS);
        assertThat(control.controlVersion()).isOne();
        boolean released = control.assignment().released();
        verifyTransitions(released ? 0 : 1);
        assertThat(fleet.vehicle(vehicle).status()).isEqualTo(released ? "AVAILABLE" : "ASSIGNED");
    }

    @Test
    void abortAndTransferHaveExactlyOneWinner() throws Exception {
        prepare();
        race(() -> resolve(Outcome.OPENED), () -> resolve(Outcome.NOT_OPENED_FINAL));
        var terminal = handoffs.handoff(op, binding.handoffId(), RENTALS);
        assertThat(terminal.phase()).isIn(Phase.ABORTED, Phase.TRANSFERRED);
        var holder = terminal.phase() == Phase.ABORTED ? RESERVATIONS : RENTALS;
        assertThat(handoffs.read(op, holder).controlVersion()).isEqualTo(2);
        assertThat(fleet.vehicle(vehicle).status()).isEqualTo("ASSIGNED");
        verifyTransitions(2);
    }

    void race(Runnable left, Runnable right) throws Exception {
        var gate = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> compete(gate, left));
            var b = pool.submit(() -> compete(gate, right));
            assertThat(new String[]{a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS)})
                    .containsExactlyInAnyOrder("SUCCESS", "CONFLICT");
        } finally {
            pool.shutdownNow();
        }
    }

    String compete(CyclicBarrier gate, Runnable action) throws Exception {
        gate.await(5, TimeUnit.SECONDS);
        try {
            action.run();
            return "SUCCESS";
        } catch (Failure failure) {
            return failure.code();
        }
    }
}
