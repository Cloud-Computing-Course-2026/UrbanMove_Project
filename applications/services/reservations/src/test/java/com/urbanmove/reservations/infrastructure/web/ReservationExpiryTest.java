package com.urbanmove.reservations.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.reservations.application.CreateReservation;
import com.urbanmove.reservations.application.ExpireReservations;
import com.urbanmove.reservations.application.FleetAssignments;
import com.urbanmove.reservations.application.ReconcileAssignments;
import com.urbanmove.reservations.application.ReservationEvents;
import com.urbanmove.reservations.application.ReservationRepository;
import com.urbanmove.reservations.application.ReservationUseCases;
import com.urbanmove.reservations.application.UnitOfWork;
import com.urbanmove.reservations.application.VehicleAssignmentRepository;
import com.urbanmove.reservations.domain.Reservation;
import com.urbanmove.reservations.domain.ReservationStatus;
import com.urbanmove.reservations.domain.TransitionRejectedException;
import com.urbanmove.reservations.domain.TransitionRejectedException.Reason;
import com.urbanmove.reservations.infrastructure.persistence.TestDatabase;
import com.urbanmove.reservations.support.MutableClock;
import com.urbanmove.reservations.support.OpenApiContract;
import com.urbanmove.reservations.support.SimulatedServices;
import com.urbanmove.reservations.support.TestTokens;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** La operación que llama reservation_expiry, con PostgreSQL real y el reloj controlado por cada prueba. */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class ReservationExpiryTest {
    private static final String PATH = "/api/v1/internal/reservations/expire-timed-out";
    private static final Instant START = Instant.parse("2026-12-31T10:00:00Z");
    private static final Duration TIME_TO_LIVE = Duration.ofMinutes(15);
    private static final Instant DUE = START.plus(TIME_TO_LIVE);
    private static final String RESERVED = "urbanmove.reservations.VehicleReserved.v1";
    private static final String CANCELLED = "urbanmove.reservations.ReservationCancelled.v1";
    private static final String EXPIRED = "urbanmove.reservations.ReservationExpired.v1";
    private static final SimulatedServices SERVICES = new SimulatedServices();
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    MockMvc mvc;
    @Autowired
    CreateReservation create;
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

    @AfterAll
    static void stop() {
        SERVICES.close();
    }

    // --- Respuesta y token ---

    @Test
    void withNothingDueItAnswersZero() throws Exception {
        assertExpired(0, false);
        reserve();
        assertExpired(0, false);
    }

    @Test
    void withoutTheRightTokenItAnswers401AndExpiresNothing(CapturedOutput output) throws Exception {
        Reservation reservation = reserve();
        clock.set(DUE);

        for (String token : new String[]{null, "", "otro-token", TestTokens.INTERNAL + "x"}) {
            MockHttpServletResponse response = call(token);
            assertThat(response.getStatus()).isEqualTo(401);
            assertThat(JSON.readTree(response.getContentAsString()).path("code").asText()).isEqualTo("UNAUTHORIZED");
        }
        assertThat(statusOf(reservation)).isEqualTo(ReservationStatus.PENDING);
        assertExpired(1, false);
        assertThat(output).doesNotContain(TestTokens.INTERNAL).doesNotContain("otro-token");
    }

    // --- Vencimiento ---

    @Test
    void aReservationExpiresFromTheExactInstantOn() throws Exception {
        Reservation reservation = reserve();

        clock.set(DUE.minusNanos(1000)); // PostgreSQL guarda microsegundos: es el último instante anterior.
        assertExpired(0, false);
        assertThat(statusOf(reservation)).isEqualTo(ReservationStatus.PENDING);

        clock.set(DUE);
        assertExpired(1, false);
        assertThat(statusOf(reservation)).isEqualTo(ReservationStatus.EXPIRED);
    }

    @Test
    void ifTheFunctionIsLateItStillExpiresAndRepeatingChangesNothing() throws Exception {
        Reservation reservation = confirmed(reserve());
        clock.set(DUE.plus(Duration.ofHours(3)));

        assertExpired(1, false);
        Reservation expired = find(reservation);
        assertThat(expired.status()).isEqualTo(ReservationStatus.EXPIRED);
        assertExpired(0, false);

        assertThat(find(reservation)).isEqualTo(expired);
        assertThat(events()).containsExactly(RESERVED, EXPIRED);
    }

    @Test
    void itDoesNotCallFleetAndTheReconcilerReleasesTheVehicle() throws Exception {
        Reservation reservation = reserve();
        clock.set(DUE);
        int calls = SERVICES.calls().size();

        assertExpired(1, false);

        assertThat(SERVICES.calls()).hasSize(calls);
        assertThat(SERVICES.isVehicleTaken(reservation.vehicleId())).isTrue();
        assertThat(reconcile.reconcileNext()).isTrue();
        assertThat(SERVICES.isVehicleTaken(reservation.vehicleId())).isFalse();
        assertThat(reserve(reservation.vehicleId()).assignedAt()).isNotNull();
    }

    @Test
    void withoutVehicleReservedThereIsNoReservationExpired() throws Exception {
        SERVICES.nextAnswers(503);
        Reservation withoutVehicle = reserve();
        clock.set(DUE);

        assertExpired(1, false);

        assertThat(statusOf(withoutVehicle)).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(events()).isEmpty();
    }

    @Test
    void whatIsStartingOrFinishedDoesNotExpire() throws Exception {
        Reservation starting = confirmed(reserve());
        jdbc.update("UPDATE reservations SET status = 'STARTING' WHERE public_id = ?", starting.id());
        Reservation cancelled = reserve();
        useCases(clock, outbox).cancel().cancel(cancelled.id(), cancelled.userId());
        clock.set(DUE);

        assertExpired(0, false);

        assertThat(statusOf(starting)).isEqualTo(ReservationStatus.STARTING);
        assertThat(statusOf(cancelled)).isEqualTo(ReservationStatus.CANCELLED);
    }

    // --- Lotes y fallos ---

    @Test
    void itExpiresTheHundredOldestAndTellsThatThereAreMore() throws Exception {
        List<Reservation> fromOldest = new java.util.ArrayList<>();
        for (int i = 0; i < 103; i++) {
            fromOldest.add(reserve());
            clock.advance(Duration.ofSeconds(1));
        }
        clock.advance(TIME_TO_LIVE);

        assertExpired(100, true);
        assertThat(fromOldest.subList(0, 100)).allMatch(old -> statusOf(old) == ReservationStatus.EXPIRED);
        assertThat(fromOldest.subList(100, 103)).allMatch(recent -> statusOf(recent) == ReservationStatus.PENDING);
        assertExpired(3, false);
    }

    @Test
    void aReservationThatFailsDoesNotBlockTheOthers(CapturedOutput output) throws Exception {
        Reservation broken = reserve();
        clock.advance(Duration.ofSeconds(1));
        List<Reservation> others = List.of(reserve(), reserve());
        // Un dato incoherente que no debería darse: sin su asignación no se puede anotar la liberación.
        jdbc.update("DELETE FROM fleet_assignments WHERE reservation_id = ?", broken.id());
        clock.set(DUE.plusSeconds(1));

        assertExpired(2, true);

        assertThat(others).allMatch(other -> statusOf(other) == ReservationStatus.EXPIRED);
        assertThat(find(broken)).isEqualTo(broken); // Se deshizo entera, también su evento.
        assertThat(events()).containsExactlyInAnyOrder(RESERVED, RESERVED, RESERVED, EXPIRED, EXPIRED);
        assertThat(output).contains("No se ha podido caducar la reserva " + broken.id());
    }

    @Test
    void itStopsInTimeToAnswerTheFunction() {
        for (int i = 0; i < 5; i++) {
            reserve();
        }
        clock.set(DUE);
        ReservationEvents slow = (type, reservation, occurredAt) -> {
            outbox.append(type, reservation, occurredAt);
            clock.advance(Duration.ofSeconds(1));
        };

        assertThat(useCases(clock, slow).expire().expireDue()).isEqualTo(new ExpireReservations.Result(3, true));
    }

    // --- Carreras ---

    @RepeatedTest(5)
    void twoSimultaneousCallsNeverExpireTheSameReservation() throws Exception {
        int due = 30;
        for (int i = 0; i < due; i++) {
            reserve();
        }
        clock.set(DUE);
        ExpireReservations expire = useCases(clock, outbox).expire();
        CyclicBarrier start = new CyclicBarrier(2);

        CompletableFuture<Integer> one = async(() -> together(start, () -> expire.expireDue().expired()));
        CompletableFuture<Integer> other = async(() -> together(start, () -> expire.expireDue().expired()));

        assertThat(result(one) + result(other)).isEqualTo(due);
        assertThat(events()).filteredOn(EXPIRED::equals).hasSize(due);
        assertExpired(0, false);
    }

    /** El usuario decide justo antes del vencimiento y la función, en el instante exacto. */
    @ParameterizedTest
    @ValueSource(strings = {"confirm", "cancel"})
    void competingWithTheUserEndsInOneConsistentState(String action) throws Exception {
        for (int round = 0; round < 10; round++) {
            startClean();
            Reservation reservation = reserve();
            clock.set(DUE);
            CyclicBarrier start = new CyclicBarrier(2);

            CompletableFuture<Throwable> user = async(() -> together(start, () -> actJustInTime(action, reservation)));
            CompletableFuture<Integer> function = async(() -> together(start,
                    () -> useCases(clock, outbox).expire().expireDue().expired()));

            Throwable rejection = result(user);
            int expired = result(function);
            if (rejection != null) {
                assertExpiredRejection(rejection);
                assertThat(expired).isEqualTo(1);
            }
            boolean cancelled = action.equals("cancel") && rejection == null;
            // Una confirmada también vence: si la función la encontró ocupada, la caduca la siguiente llamada.
            assertExpired(cancelled ? 0 : 1 - expired, false);
            assertThat(statusOf(reservation)).isEqualTo(cancelled ? ReservationStatus.CANCELLED : ReservationStatus.EXPIRED);
            assertThat(events()).containsExactly(RESERVED, cancelled ? CANCELLED : EXPIRED);
        }
    }

    @Test
    void itSkipsAReservationThatTheUserIsChangingInsteadOfWaiting() throws Exception {
        Reservation reservation = reserve();
        clock.set(DUE);

        ExpireReservations.Result meanwhile = unitOfWork.call(() -> {
            assertThat(reservations.update(reservation.confirm(DUE.minusSeconds(1)))).isTrue();
            return result(async(() -> useCases(clock, outbox).expire().expireDue()));
        });

        assertThat(meanwhile).isEqualTo(new ExpireReservations.Result(0, true));
        assertExpired(1, false);
    }

    @ParameterizedTest
    @ValueSource(strings = {"confirm", "cancel"})
    void ifTheFunctionArrivesFirstTheUserIsRejected(String action) {
        Reservation reservation = reserve();
        clock.set(DUE);
        AtomicReference<CompletableFuture<Throwable>> user = new AtomicReference<>();
        // El usuario actúa con la caducidad ya escrita y sin confirmar: lee la versión anterior y espera al guardar.
        ReservationEvents whileExpiring = (type, expired, occurredAt) -> {
            outbox.append(type, expired, occurredAt);
            user.set(async(() -> actJustInTime(action, reservation)));
            waitUntilSomeoneIsBlocked();
        };

        assertThat(useCases(clock, whileExpiring).expire().expireDue().expired()).isEqualTo(1);

        assertExpiredRejection(result(user.get()));
        assertThat(statusOf(reservation)).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(events()).containsExactly(RESERVED, EXPIRED);
    }

    private void waitUntilSomeoneIsBlocked() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() "
                + "AND wait_event_type = 'Lock'", Long.class) == 0) {
            assertThat(System.nanoTime()).as("el usuario debía quedar esperando").isLessThan(deadline);
            Thread.onSpinWait();
        }
    }

    /** @return el rechazo, o null si se aceptó */
    private Throwable actJustInTime(String action, Reservation reservation) {
        ReservationUseCases justInTime = useCases(new MutableClock(DUE.minusNanos(1000)), outbox);
        return catchThrowable(() -> {
            if (action.equals("confirm")) {
                justInTime.confirm().confirm(reservation.id(), reservation.userId());
            } else {
                justInTime.cancel().cancel(reservation.id(), reservation.userId());
            }
        });
    }

    private static void assertExpiredRejection(Throwable rejection) {
        assertThat(rejection).isInstanceOfSatisfying(TransitionRejectedException.class,
                rejected -> assertThat(rejected.reason()).isEqualTo(Reason.RESERVATION_EXPIRED));
    }

    private static <T> CompletableFuture<T> async(Supplier<T> action) {
        CompletableFuture<T> result = new CompletableFuture<>();
        new Thread(() -> {
            try {
                result.complete(action.get());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        }).start();
        return result;
    }

    private static <T> T together(CyclicBarrier start, Supplier<T> action) {
        try {
            start.await(10, TimeUnit.SECONDS);
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
        return action.get();
    }

    private static <T> T result(CompletableFuture<T> running) {
        return running.orTimeout(20, TimeUnit.SECONDS).join();
    }

    private ReservationUseCases useCases(Clock userClock, ReservationEvents events) {
        return new ReservationUseCases(reservations, assignments, events, unitOfWork, fleet, userClock, TIME_TO_LIVE);
    }

    private Reservation reserve() {
        return reserve(UUID.randomUUID());
    }

    private Reservation reserve(UUID vehicle) {
        return create.create(UUID.randomUUID(), vehicle, UUID.randomUUID(), UUID.randomUUID()).reservation();
    }

    private Reservation confirmed(Reservation reservation) {
        return useCases(clock, outbox).confirm().confirm(reservation.id(), reservation.userId());
    }

    private Reservation find(Reservation reservation) {
        return reservations.findById(reservation.id()).orElseThrow();
    }

    /** Lo guardado en la base, no lo que vería el usuario. */
    private ReservationStatus statusOf(Reservation reservation) {
        return find(reservation).status();
    }

    private List<String> events() {
        return jdbc.queryForList("SELECT routing_key FROM reservations_outbox ORDER BY created_at, version", String.class);
    }

    private void assertExpired(int expired, boolean hasMore) throws Exception {
        MockHttpServletResponse response = call(TestTokens.INTERNAL);
        JsonNode body = JSON.readTree(response.getContentAsString());
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(body).isEqualTo(JSON.createObjectNode().put("expired", expired).put("hasMore", hasMore));
    }

    /** La misma petición que hace handler.py. La respuesta debe estar en el contrato. */
    private MockHttpServletResponse call(String token) throws Exception {
        var request = post(PATH).contentType(MediaType.APPLICATION_JSON).content("{}");
        MockHttpServletResponse response = mvc.perform(token == null ? request : request.header("X-Internal-Token", token))
                .andReturn().getResponse();
        OpenApiContract.RESERVATIONS.checkResponse("POST", PATH, response.getStatus(), response.getContentType(),
                response.getContentAsString(StandardCharsets.UTF_8));
        return response;
    }
}
