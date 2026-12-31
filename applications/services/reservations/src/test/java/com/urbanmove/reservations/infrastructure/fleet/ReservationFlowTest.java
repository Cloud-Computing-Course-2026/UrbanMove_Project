package com.urbanmove.reservations.infrastructure.fleet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion.VersionFlag;
import com.urbanmove.reservations.application.CancelReservation;
import com.urbanmove.reservations.application.ConfirmReservation;
import com.urbanmove.reservations.application.CreateReservation;
import com.urbanmove.reservations.application.FleetAnswer;
import com.urbanmove.reservations.application.FleetAssignments;
import com.urbanmove.reservations.application.IdempotencyKeyReusedException;
import com.urbanmove.reservations.application.ReconcileAssignments;
import com.urbanmove.reservations.application.ReservationConflictException;
import com.urbanmove.reservations.application.ReservationEvents;
import com.urbanmove.reservations.application.ReservationNotFoundException;
import com.urbanmove.reservations.application.ReservationRepository;
import com.urbanmove.reservations.application.ReservationUseCases;
import com.urbanmove.reservations.application.UnitOfWork;
import com.urbanmove.reservations.application.VehicleAssignmentRepository;
import com.urbanmove.reservations.domain.AssignmentPhase;
import com.urbanmove.reservations.domain.CancellationReason;
import com.urbanmove.reservations.domain.Reservation;
import com.urbanmove.reservations.domain.ReservationStatus;
import com.urbanmove.reservations.domain.TransitionRejectedException;
import com.urbanmove.reservations.domain.TransitionRejectedException.Reason;
import com.urbanmove.reservations.domain.VehicleAssignment;
import com.urbanmove.reservations.infrastructure.persistence.TestDatabase;
import com.urbanmove.reservations.support.MutableClock;
import com.urbanmove.reservations.support.OpenApiContract;
import com.urbanmove.reservations.support.SimulatedServices;
import com.urbanmove.reservations.support.SimulatedServices.Call;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Los casos de uso completos, con PostgreSQL real y Flota e Identidad simuladas. El tiempo lo mueve cada prueba. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class ReservationFlowTest {
    private static final Instant START = Instant.parse("2026-12-31T10:00:00Z");
    private static final Duration TIME_TO_LIVE = Duration.ofMinutes(15);
    private static final String RESERVED = "urbanmove.reservations.VehicleReserved.v1";
    private static final String CANCELLED = "urbanmove.reservations.ReservationCancelled.v1";
    private static final String EXPIRED = "urbanmove.reservations.ReservationExpired.v1";
    private static final SimulatedServices SERVICES = new SimulatedServices();
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    CreateReservation create;
    @Autowired
    ConfirmReservation confirm;
    @Autowired
    CancelReservation cancel;
    @Autowired
    ReconcileAssignments reconcile;
    @Autowired
    ReservationRepository reservations;
    @Autowired
    VehicleAssignmentRepository assignments;
    @Autowired
    ReservationEvents outbox;
    @Autowired
    UnitOfWork unitOfWork;
    @Autowired
    FleetAssignments fleet;
    @Autowired
    MutableClock clock;
    @Autowired
    JdbcTemplate jdbc;

    private final UUID user = UUID.randomUUID();
    private final UUID vehicle = UUID.randomUUID();

    @TestConfiguration
    static class ControlledTime {
        @Bean
        @Primary
        MutableClock controlledClock() {
            return new MutableClock(START);
        }
    }

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        TestDatabase.configure(registry);
        registry.add("reservations.fleet.url", SERVICES::url);
        registry.add("reservations.identity.url", SERVICES::url);
        registry.add("reservations.identity.client-secret", () -> SimulatedServices.CLIENT_SECRET);
    }

    @BeforeEach
    void startClean() {
        jdbc.execute("TRUNCATE reservations CASCADE");
        SERVICES.reset();
        clock.set(START);
    }

    @AfterEach
    void contractsAreRespected() throws Exception {
        OpenApiContract.checkAll(SERVICES.calls());
        try (InputStream file = getClass().getResourceAsStream("/static/reservation.v1.schema.json")) {
            var schema = JsonSchemaFactory.getInstance(VersionFlag.V7).getSchema(JSON.readTree(file),
                    SchemaValidatorsConfig.builder().formatAssertionsEnabled(true).build());
            for (String payload : jdbc.queryForList("SELECT payload::text FROM reservations_outbox", String.class)) {
                assertThat(schema.validate(JSON.readTree(payload))).as(payload).isEmpty();
            }
        }
    }

    @AfterAll
    static void stop() {
        SERVICES.close();
    }

    // --- Crear ---

    @Test
    void createsTheReservationAndGetsTheVehicle() throws Exception {
        UUID correlationId = UUID.randomUUID();

        Reservation created = create.create(user, vehicle, UUID.randomUUID(), correlationId).reservation();

        assertThat(created.status()).isEqualTo(ReservationStatus.PENDING);
        assertThat(created.assignedAt()).isEqualTo(START);
        assertThat(created.expiresAt()).isEqualTo(START.plus(TIME_TO_LIVE));
        assertThat(phaseOf(created)).isEqualTo(AssignmentPhase.ASSIGNED);
        JsonNode event = JSON.readTree(jdbc.queryForObject("SELECT payload::text FROM reservations_outbox", String.class));
        assertThat(event.path("type").asText()).isEqualTo(RESERVED);
        assertThat(event.path("correlationid").asText()).isEqualTo(correlationId.toString());
        assertThat(event.at("/data/userId").asText()).isEqualTo(user.toString());
        assertThat(reconcile.reconcileNext()).isFalse();
    }

    @Test
    void whenFleetIsCalledEverythingIsSavedAndNoTransactionIsOpen() {
        AtomicReference<List<Long>> seen = new AtomicReference<>();
        SERVICES.beforeNext(() -> seen.set(List.of(
                count("SELECT count(*) FROM fleet_assignments WHERE phase = 'REQUESTED'"),
                count("SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() "
                        + "AND state LIKE 'idle in transaction%'"))));

        Reservation created = reserve();

        assertThat(seen.get()).containsExactly(1L, 0L);
        assertThat(SERVICES.claims()).extracting(Call::operationId).containsExactly(assignmentOf(created).operationId());
    }

    @Test
    void repeatingTheKeyReturnsTheSameReservationWithoutCallingFleetAgain() {
        UUID key = UUID.randomUUID();
        Reservation first = create.create(user, vehicle, key, UUID.randomUUID()).reservation();
        cancel.cancel(first.id(), user);
        int calls = SERVICES.fleetCalls().size();

        CreateReservation.Result repeated = create.create(user, vehicle, key, UUID.randomUUID());

        assertThat(repeated.replayed()).isTrue();
        assertThat(repeated.reservation().id()).isEqualTo(first.id());
        assertThat(repeated.reservation().status()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(SERVICES.fleetCalls()).hasSize(calls);
        assertThatThrownBy(() -> create.create(user, UUID.randomUUID(), key, UUID.randomUUID()))
                .isInstanceOf(IdempotencyKeyReusedException.class);
    }

    @RepeatedTest(3)
    void twoSimultaneousRequestsWithTheSameKeyCreateOneReservation() {
        UUID key = UUID.randomUUID();
        Callable<Object> request = () -> create.create(user, vehicle, key, UUID.randomUUID()).reservation().id();

        assertThat(simultaneously(request, request)).doesNotHaveAnyElementsOfTypes(Exception.class)
                .allMatch(id -> id.equals(onlyReservation()));
        assertThat(SERVICES.claims()).hasSize(1);
    }

    @RepeatedTest(5)
    void whenTwoUsersWantTheSameVehicleOnlyOneGetsIt() {
        Callable<Object> request = () -> create.create(UUID.randomUUID(), vehicle, UUID.randomUUID(), UUID.randomUUID())
                .reservation();

        List<Object> results = simultaneously(request, request);

        assertThat(results).filteredOn(Reservation.class::isInstance).singleElement()
                .satisfies(winner -> assertThat(((Reservation) winner).assignedAt()).isNotNull());
        assertThat(results).filteredOn(ReservationConflictException.class::isInstance).hasSize(1);
        assertThat(SERVICES.claims()).hasSize(1);
        assertThat(events()).containsExactly(RESERVED);
    }

    @ParameterizedTest
    @CsvSource({"404,VEHICLE_NOT_FOUND", "409,VEHICLE_UNAVAILABLE"})
    void aRejectionCancelsTheReservationWithoutEvents(int status, CancellationReason reason) {
        if (status == 404) {
            SERVICES.vehicleDoesNotExist(vehicle);
        } else {
            SERVICES.vehicleTakenByAnotherOperation(vehicle);
        }

        Reservation rejected = reserve();

        assertThat(rejected.status()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(rejected.cancellationReason()).isEqualTo(reason);
        assertThat(phaseOf(rejected)).isEqualTo(AssignmentPhase.CLOSED);
        assertThat(SERVICES.fleetCalls()).extracting(Call::status).containsExactly(status);
        assertThat(events()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 403})
    void anUnexpectedAnswerIsLeftForReviewWithoutReleasing(int status) {
        SERVICES.nextAnswers(status);

        Reservation reservation = reserve();

        assertThat(reservation.cancellationReason()).isEqualTo(CancellationReason.FLEET_UNAVAILABLE);
        assertThat(phaseOf(reservation)).isEqualTo(AssignmentPhase.NEEDS_REVIEW);
        clock.advance(Duration.ofHours(1));
        assertThat(reconcile.reconcileNext()).isFalse();
        assertThat(SERVICES.fleetCalls()).hasSize(1);
        assertThat(events()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"503", "lost"})
    void withoutAnAnswerItRepeatsTheSameOperation(String failure) {
        failNext(failure);

        Reservation pending = reserve();
        assertThat(pending.status()).isEqualTo(ReservationStatus.PENDING);
        assertThat(pending.assignedAt()).isNull();
        assertThat(events()).isEmpty();
        assertThat(reconcile.reconcileNext()).isFalse(); // Todavía no toca.

        clock.advance(Duration.ofSeconds(1));
        assertThat(reconcile.reconcileNext()).isTrue();

        assertThat(find(pending).assignedAt()).isEqualTo(START.plusSeconds(1));
        assertThat(SERVICES.claims()).extracting(Call::operationId).hasSize(2)
                .containsOnly(assignmentOf(pending).operationId());
        assertThat(events()).containsExactly(RESERVED);
    }

    @Test
    void afterSixtySecondsWithoutAnswerItCancelsAndReleasesJustInCase() {
        SERVICES.always(503);
        Reservation reservation = reserve();

        List<Long> claimSeconds = new ArrayList<>(List.of(0L));
        for (int second = 1; second <= 60; second++) {
            clock.set(START.plusSeconds(second));
            int before = SERVICES.claims().size();
            reconcile.reconcileNext();
            if (SERVICES.claims().size() > before) {
                claimSeconds.add((long) second);
            }
        }

        assertThat(claimSeconds).containsExactly(0L, 1L, 3L, 7L, 15L, 31L);
        assertThat(find(reservation).status()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(find(reservation).cancellationReason()).isEqualTo(CancellationReason.FLEET_UNAVAILABLE);
        assertThat(phaseOf(reservation)).isEqualTo(AssignmentPhase.RELEASE_PENDING);

        // Flota vuelve y no conoce la operación, pero una petición de asignar aún podría estar en camino.
        SERVICES.always(0);
        reconcileUntil(START.plusSeconds(149));
        assertThat(phaseOf(reservation)).isEqualTo(AssignmentPhase.RELEASE_PENDING);
        reconcileUntil(START.plusSeconds(210));
        assertThat(phaseOf(reservation)).isEqualTo(AssignmentPhase.CLOSED);
        assertThat(SERVICES.releases()).isEmpty();
        assertThat(events()).isEmpty();
    }

    @Test
    void aClaimThatArrivesAfterGivingUpIsReleased() {
        SERVICES.always(503);
        Reservation reservation = reserve();
        clock.advance(Duration.ofSeconds(60));
        reconcile.reconcileNext();
        SERVICES.always(0);
        clock.advance(Duration.ofSeconds(1));
        reconcile.reconcileNext(); // 404: todavía no es definitivo.
        assertThat(phaseOf(reservation)).isEqualTo(AssignmentPhase.RELEASE_PENDING);

        fleet.claim(assignmentOf(reservation).operationId(), vehicle);
        assertThat(SERVICES.isVehicleTaken(vehicle)).isTrue();
        reconcileUntil(clock.instant().plusSeconds(70));

        assertReleased(reservation);
    }

    @Test
    void aRejectionOnARetryIsCheckedBeforeClosing() {
        SERVICES.nextAnswers(503);
        Reservation reservation = reserve();
        SERVICES.vehicleTakenByAnotherOperation(vehicle);
        clock.advance(Duration.ofSeconds(1));

        reconcile.reconcileNext();

        assertThat(find(reservation).cancellationReason()).isEqualTo(CancellationReason.VEHICLE_UNAVAILABLE);
        assertThat(phaseOf(reservation)).isEqualTo(AssignmentPhase.RELEASE_PENDING);
        reconcileUntil(START.plusSeconds(220));
        assertThat(phaseOf(reservation)).isEqualTo(AssignmentPhase.CLOSED);
    }

    // --- Caídas y respuestas tardías ---

    @Test
    void ifTheProcessDiesBetweenBothTransactionsAnotherOneFinishes() {
        FleetAssignments dyingAfterTheCall = new FleetAssignments() {
            @Override
            public FleetAnswer claim(UUID operationId, UUID vehicleId) {
                fleet.claim(operationId, vehicleId);
                throw new ProcessKilled();
            }

            @Override
            public FleetAnswer find(UUID operationId) {
                throw new ProcessKilled();
            }

            @Override
            public FleetAnswer release(UUID operationId, String controlTag, UUID releaseKey) {
                throw new ProcessKilled();
            }
        };
        assertThatThrownBy(() -> useCases(outbox, dyingAfterTheCall).create()
                .create(user, vehicle, UUID.randomUUID(), UUID.randomUUID())).isInstanceOf(ProcessKilled.class);
        Reservation reservation = reservations.findById(onlyReservation()).orElseThrow();
        assertThat(reservation.assignedAt()).isNull();

        clock.advance(Duration.ofSeconds(29));
        assertThat(reconcile.reconcileNext()).isFalse(); // El intento original aún podría estar en curso.
        clock.advance(Duration.ofSeconds(1));
        assertThat(reconcile.reconcileNext()).isTrue();

        assertThat(find(reservation).assignedAt()).isNotNull();
        assertThat(SERVICES.claims()).extracting(Call::status).containsExactly(201, 200);
        assertThat(events()).containsExactly(RESERVED);
    }

    @Test
    void ifTheProcessWasDownForLongItCancelsAndReleasesTheVehicle() {
        SERVICES.nextAnswerIsLost();
        Reservation reservation = reserve();
        clock.advance(Duration.ofMinutes(20));

        assertThat(reconcile.reconcileNext()).isTrue();
        assertThat(find(reservation).status()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(reconcile.reconcileNext()).isTrue();

        assertReleased(reservation);
        assertThat(SERVICES.claims()).hasSize(1);
        assertThat(events()).isEmpty();
    }

    @Test
    void aLateConfirmationDoesNotReopenACancelledReservation() {
        SERVICES.beforeNextAnswerArrives(() -> {
            // Flota ya ha asignado, pero el usuario cancela antes de que llegue la respuesta. La liberación falla.
            SERVICES.nextAnswers(503);
            cancel.cancel(onlyReservation(), user);
        });

        Reservation reservation = reserve();

        assertThat(reservation.status()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(assignmentOf(reservation).controlTag()).isNotNull();
        clock.advance(Duration.ofSeconds(30));
        assertThat(reconcile.reconcileNext()).isTrue();
        assertReleased(reservation);
        assertThat(events()).isEmpty();
    }

    @Test
    void aLateConfirmationDoesNotReopenAnExpiredReservation() {
        SERVICES.beforeNextAnswerArrives(() -> clock.advance(TIME_TO_LIVE));

        Reservation reservation = reserve();

        assertThat(reservation.status()).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(SERVICES.isVehicleTaken(vehicle)).isTrue();
        assertThat(reconcile.reconcileNext()).isTrue();
        assertReleased(reservation);
        assertThat(events()).isEmpty();
    }

    // --- Confirmar ---

    @Test
    void confirmsAnOwnReservationAndRepeatingItChangesNothing() {
        Reservation reservation = reserve();

        Reservation confirmed = confirm.confirm(reservation.id(), user);

        assertThat(confirmed.status()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(confirm.confirm(reservation.id(), user)).isEqualTo(confirmed);
        assertThatThrownBy(() -> confirm.confirm(reservation.id(), UUID.randomUUID()))
                .isInstanceOf(ReservationNotFoundException.class);
        assertThat(events()).containsExactly(RESERVED);
    }

    @Test
    void cannotConfirmWithoutAVehicle() {
        SERVICES.nextAnswers(503);
        Reservation reservation = reserve();

        assertThat(rejection(() -> confirm.confirm(reservation.id(), user))).isEqualTo(Reason.ASSIGNMENT_PENDING);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void confirmingOrCancellingTooLateExpiresTheReservation(boolean confirming) {
        Reservation reservation = reserve();
        clock.advance(TIME_TO_LIVE);

        assertThat(rejection(() -> {
            if (confirming) {
                confirm.confirm(reservation.id(), user);
            } else {
                cancel.cancel(reservation.id(), user);
            }
        })).isEqualTo(Reason.RESERVATION_EXPIRED);

        assertThat(find(reservation).status()).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(events()).containsExactly(RESERVED, EXPIRED);
        assertThat(SERVICES.releases()).isEmpty(); // Al caducar libera siempre el reconciliador.
        reconcile.reconcileNext();
        assertReleased(reservation);
    }

    // --- Cancelar y liberar ---

    @Test
    void cancellingReleasesTheVehicleImmediately() {
        Reservation reservation = reserve();

        Reservation cancelled = cancel.cancel(reservation.id(), user);

        assertThat(cancelled.cancellationReason()).isEqualTo(CancellationReason.USER_REQUESTED);
        assertReleased(reservation);
        assertThat(cancel.cancel(reservation.id(), user)).isEqualTo(cancelled);
        assertThat(SERVICES.releases()).hasSize(1);
        assertThat(events()).containsExactly(RESERVED, CANCELLED);
    }

    @Test
    void ifReleasingFailsTheUserStillSeesItCancelledAndRetriesAreIdentical() {
        Reservation reservation = reserve();
        SERVICES.nextAnswerIsLost();
        assertThat(cancel.cancel(reservation.id(), user).status()).isEqualTo(ReservationStatus.CANCELLED);

        SERVICES.always(503);
        List<Long> waits = new ArrayList<>();
        for (int retry = 0; retry < 9; retry++) {
            Instant next = assignmentOf(reservation).nextActionAt();
            waits.add(Duration.between(clock.instant(), next).toSeconds());
            clock.set(next);
            assertThat(reconcile.reconcileNext()).isTrue();
        }
        SERVICES.always(0);
        clock.advance(Duration.ofSeconds(60));
        reconcile.reconcileNext();

        assertThat(waits).containsExactly(1L, 2L, 4L, 8L, 16L, 32L, 60L, 60L, 60L);
        assertReleased(reservation);
        assertThat(SERVICES.releases()).hasSize(11);
        assertThat(SERVICES.releases()).extracting(call -> call.headers().get("Idempotency-Key")).containsOnly(
                assignmentOf(reservation).releaseKey().toString());
        assertThat(SERVICES.releases()).extracting(call -> call.headers().get("If-Match")).containsOnly(
                assignmentOf(reservation).controlTag());
    }

    @ParameterizedTest
    @ValueSource(ints = {403, 409, 412, 428})
    void aReleaseThatRepeatingCannotFixIsLeftForReview(int status) {
        Reservation reservation = reserve();
        SERVICES.nextAnswers(status);

        assertThat(cancel.cancel(reservation.id(), user).status()).isEqualTo(ReservationStatus.CANCELLED);

        assertThat(phaseOf(reservation)).isEqualTo(AssignmentPhase.NEEDS_REVIEW);
        clock.advance(Duration.ofHours(1));
        assertThat(reconcile.reconcileNext()).isFalse();
        assertThat(SERVICES.releases()).hasSize(1);
        assertThat(SERVICES.isVehicleTaken(vehicle)).isTrue();
    }

    @RepeatedTest(3)
    void twoReconcilersNeverTakeTheSameAssignment() {
        int pending = 10;
        for (int i = 0; i < pending; i++) {
            UUID owner = UUID.randomUUID();
            Reservation reservation = create.create(owner, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID())
                    .reservation();
            SERVICES.nextAnswers(503);
            cancel.cancel(reservation.id(), owner);
        }
        clock.advance(Duration.ofSeconds(1));
        int before = SERVICES.releases().size();
        Callable<Object> replica = () -> {
            int done = 0;
            while (reconcile.reconcileNext()) {
                done++;
            }
            return done;
        };

        List<Object> done = simultaneously(replica, replica);

        assertThat((Integer) done.get(0) + (Integer) done.get(1)).isEqualTo(pending);
        assertThat(SERVICES.releases().subList(before, SERVICES.releases().size())).extracting(Call::operationId)
                .hasSize(pending).doesNotHaveDuplicates();
        assertThat(count("SELECT count(*) FROM fleet_assignments WHERE phase = 'CLOSED'")).isEqualTo(pending);
    }

    @Test
    void aReconcilerSkipsWhatAnotherOneHasLockedInsteadOfWaiting() {
        SERVICES.nextAnswers(503);
        reserve();
        clock.advance(Duration.ofSeconds(1));

        boolean found = unitOfWork.call(() -> {
            assertThat(assignments.lockNextDue(clock.instant())).isPresent();
            return (Boolean) simultaneously(reconcile::reconcileNext).get(0);
        });

        assertThat(found).isFalse();
    }

    // --- Reservas vencidas y eventos ---

    @Test
    void creatingExpiresAndReleasesTheDueReservationOfThatVehicleBeforeAskingForIt() {
        UUID otherVehicle = UUID.randomUUID();
        Reservation ofTheUser = reserve();
        Reservation ofTheVehicle = create.create(UUID.randomUUID(), otherVehicle, UUID.randomUUID(), UUID.randomUUID())
                .reservation();
        clock.advance(TIME_TO_LIVE);

        Reservation created = create.create(user, otherVehicle, UUID.randomUUID(), UUID.randomUUID()).reservation();

        assertThat(created.assignedAt()).isNotNull();
        assertThat(List.of(find(ofTheUser), find(ofTheVehicle))).extracting(Reservation::status)
                .containsOnly(ReservationStatus.EXPIRED);
        assertThat(phaseOf(ofTheVehicle)).isEqualTo(AssignmentPhase.CLOSED);
        assertThat(events()).containsExactlyInAnyOrder(RESERVED, RESERVED, RESERVED, EXPIRED, EXPIRED);
        // El otro vehículo que tenía el usuario no lo espera nadie: lo libera el reconciliador.
        assertThat(phaseOf(ofTheUser)).isEqualTo(AssignmentPhase.RELEASE_PENDING);
        new ReconciliationJob(reconcile).run();
        assertReleased(ofTheUser);
    }

    @Test
    void ifThatReleaseFailsTheNormalFlowContinues() {
        Reservation due = reserve();
        clock.advance(TIME_TO_LIVE);
        SERVICES.nextAnswers(503);

        Reservation rejected = create.create(UUID.randomUUID(), vehicle, UUID.randomUUID(), UUID.randomUUID())
                .reservation();

        assertThat(rejected.cancellationReason()).isEqualTo(CancellationReason.VEHICLE_UNAVAILABLE);
        assertThat(phaseOf(due)).isEqualTo(AssignmentPhase.RELEASE_PENDING);
        clock.advance(Duration.ofSeconds(1));
        new ReconciliationJob(reconcile).run();
        assertReleased(due);
        assertThat(SERVICES.releases()).extracting(call -> call.headers().get("Idempotency-Key")).hasSize(2)
                .containsOnly(assignmentOf(due).releaseKey().toString());
    }

    @Test
    void ifTheEventCannotBeSavedTheChangeIsNotSavedEither() {
        Reservation reservation = reserve();
        ReservationEvents broken = (type, changed, occurredAt) -> {
            throw new IllegalStateException("outbox");
        };

        assertThatThrownBy(() -> useCases(broken, fleet).cancel().cancel(reservation.id(), user))
                .hasMessage("outbox");

        assertThat(find(reservation)).isEqualTo(reservation);
        assertThat(phaseOf(reservation)).isEqualTo(AssignmentPhase.ASSIGNED);
        assertThat(SERVICES.releases()).isEmpty();
    }

    private static final class ProcessKilled extends Error {
    }

    private ReservationUseCases useCases(ReservationEvents events, FleetAssignments fleetAssignments) {
        return new ReservationUseCases(reservations, assignments, events, unitOfWork, fleetAssignments, clock, TIME_TO_LIVE);
    }

    private Reservation reserve() {
        return create.create(user, vehicle, UUID.randomUUID(), UUID.randomUUID()).reservation();
    }

    private void failNext(String failure) {
        if (failure.equals("lost")) {
            SERVICES.nextAnswerIsLost();
        } else {
            SERVICES.nextAnswers(Integer.parseInt(failure));
        }
    }

    private void reconcileUntil(Instant end) {
        while (clock.instant().isBefore(end)) {
            clock.advance(Duration.ofSeconds(1));
            reconcile.reconcileNext();
        }
    }

    private void assertReleased(Reservation reservation) {
        assertThat(phaseOf(reservation)).isEqualTo(AssignmentPhase.CLOSED);
        assertThat(SERVICES.isVehicleTaken(reservation.vehicleId())).isFalse();
        assertThat(find(reservation).status()).isIn(ReservationStatus.CANCELLED, ReservationStatus.EXPIRED);
    }

    private static Reason rejection(org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        return catchThrowableOfType(action, TransitionRejectedException.class).reason();
    }

    private Reservation find(Reservation reservation) {
        return reservations.findById(reservation.id()).orElseThrow();
    }

    private VehicleAssignment assignmentOf(Reservation reservation) {
        return assignments.findByReservation(reservation.id()).orElseThrow();
    }

    private AssignmentPhase phaseOf(Reservation reservation) {
        return assignmentOf(reservation).phase();
    }

    private UUID onlyReservation() {
        return jdbc.queryForObject("SELECT public_id FROM reservations", UUID.class);
    }

    private List<String> events() {
        return jdbc.queryForList("SELECT routing_key FROM reservations_outbox ORDER BY created_at, version", String.class);
    }

    private long count(String query) {
        return jdbc.queryForObject(query, Long.class);
    }

    /** Lanza todas a la vez. Cada resultado es el valor devuelto o la excepción. */
    @SafeVarargs
    private static List<Object> simultaneously(Callable<Object>... actions) {
        ExecutorService threads = Executors.newFixedThreadPool(actions.length);
        CyclicBarrier start = new CyclicBarrier(actions.length);
        try {
            List<Future<Object>> running = new ArrayList<>();
            for (Callable<Object> action : actions) {
                running.add(threads.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    try {
                        return action.call();
                    } catch (Exception failure) {
                        return failure;
                    }
                }));
            }
            List<Object> results = new ArrayList<>();
            for (Future<Object> result : running) {
                results.add(result.get(20, TimeUnit.SECONDS));
            }
            return results;
        } catch (Exception failure) {
            throw new AssertionError(failure);
        } finally {
            threads.shutdownNow();
        }
    }
}
