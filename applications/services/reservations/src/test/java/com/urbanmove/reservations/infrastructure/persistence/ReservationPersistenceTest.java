package com.urbanmove.reservations.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanmove.reservations.application.ReservationConflictException;
import com.urbanmove.reservations.application.ReservationConflictException.Conflict;
import com.urbanmove.reservations.application.ReservationRepository;
import com.urbanmove.reservations.application.VehicleAssignmentRepository;
import com.urbanmove.reservations.domain.AssignmentPhase;
import com.urbanmove.reservations.domain.Reservation;
import com.urbanmove.reservations.domain.TransitionRejectedException;
import com.urbanmove.reservations.domain.VehicleAssignment;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Repositorios e índices contra PostgreSQL real, también con peticiones simultáneas. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class ReservationPersistenceTest {
    /** Con nanosegundos: PostgreSQL no los guarda y la reserva no debe cambiar por ello. */
    private static final Instant NOW = Instant.parse("2026-12-30T10:00:00.123456789Z");
    private static final int SIMULTANEOUS = 8;

    @Autowired
    ReservationRepository reservations;
    @Autowired
    VehicleAssignmentRepository assignments;
    @Autowired
    JdbcTemplate jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.configure(registry);
    }

    @BeforeEach
    void cleanTables() {
        jdbc.execute("TRUNCATE reservations CASCADE");
    }

    @Test
    void readsBackExactlyWhatWasStoredAfterEachChange() {
        Reservation pending = stored(newReservation());
        Reservation assigned = pending.vehicleAssigned(NOW);
        Reservation confirmed = assigned.confirm(NOW);
        Reservation cancelled = confirmed.cancelByUser(NOW);

        assertThat(find(pending)).contains(pending);
        for (Reservation changed : List.of(assigned, confirmed, cancelled)) {
            assertThat(reservations.update(changed)).isTrue();
            assertThat(find(pending)).contains(changed);
        }
    }

    @Test
    void anotherUserCannotFindTheReservation() {
        Reservation reservation = stored(newReservation());

        assertThat(reservations.findOwned(reservation.id(), UUID.randomUUID())).isEmpty();
        assertThat(reservations.findByIdempotencyKey(UUID.randomUUID(), reservation.idempotencyKey())).isEmpty();
        assertThat(reservations.findByIdempotencyKey(reservation.userId(), reservation.idempotencyKey()))
                .contains(reservation);
    }

    @Test
    void aChangeBasedOnAnOldVersionIsNotSaved() {
        Reservation pending = stored(newReservation());
        Reservation cancelled = pending.cancelByUser(NOW);
        assertThat(reservations.update(cancelled)).isTrue();

        // Flota contesta tarde: el cambio parte de la versión 0 y la reserva ya va por la 1.
        assertThat(reservations.update(pending.vehicleAssigned(NOW))).isFalse();

        assertThat(find(pending)).contains(cancelled);
    }

    @RepeatedTest(5)
    void whenConfirmingAndExpiringCompeteOnlyOneIsSaved() {
        Reservation assigned = storedWithVehicle(newReservation());
        Reservation confirmed = assigned.confirm(assigned.expiresAt().minusNanos(1));
        Reservation expired = assigned.expire(assigned.expiresAt());

        List<Boolean> saved = simultaneously(List.of(
                () -> reservations.update(confirmed), () -> reservations.update(expired)));

        assertThat(saved).containsExactlyInAnyOrder(true, false);
        assertThat(find(assigned)).contains(saved.get(0) ? confirmed : expired);
    }

    @RepeatedTest(5)
    void onlyOneOfSeveralUsersGetsTheVehicle() {
        UUID vehicle = UUID.randomUUID();

        assertOneWinner(() -> newReservation(UUID.randomUUID(), vehicle, UUID.randomUUID()),
                Conflict.VEHICLE_HAS_ACTIVE_RESERVATION);
    }

    @RepeatedTest(5)
    void aUserOnlyGetsOneOfSeveralVehicles() {
        UUID user = UUID.randomUUID();

        assertOneWinner(() -> newReservation(user, UUID.randomUUID(), UUID.randomUUID()),
                Conflict.USER_HAS_ACTIVE_RESERVATION);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONFIRMED", "STARTING"})
    void theVehicleAndTheUserStayProtectedAfterPending(String status) {
        Reservation active = storedWithVehicle(newReservation());
        forceStatus(active, status);

        assertConflict(newReservation(UUID.randomUUID(), active.vehicleId(), UUID.randomUUID()),
                Conflict.VEHICLE_HAS_ACTIVE_RESERVATION);
        assertConflict(newReservation(active.userId(), UUID.randomUUID(), UUID.randomUUID()),
                Conflict.USER_HAS_ACTIVE_RESERVATION);
    }

    @Test
    void aFinishedReservationFreesTheUserAndTheVehicle() {
        Reservation expired = storedWithVehicle(newReservation());
        reservations.update(expired.expire(expired.expiresAt()));
        Reservation cancelled = stored(newReservation(expired.userId(), expired.vehicleId(), UUID.randomUUID()));
        reservations.update(cancelled.cancelByUser(NOW));
        Reservation consumed = storedWithVehicle(newReservation(expired.userId(), expired.vehicleId(), UUID.randomUUID()));
        forceStatus(consumed, "CONSUMED");

        Reservation next = stored(newReservation(expired.userId(), expired.vehicleId(), UUID.randomUUID()));

        assertThat(find(next)).contains(next);
    }

    @Test
    void anIdempotencyKeyIsUsedOncePerUserEvenAfterFinishing() {
        Reservation first = stored(newReservation());
        reservations.update(first.cancelByUser(NOW));

        assertConflict(newReservation(first.userId(), UUID.randomUUID(), first.idempotencyKey()),
                Conflict.IDEMPOTENCY_KEY_USED);
        stored(newReservation(UUID.randomUUID(), UUID.randomUUID(), first.idempotencyKey()));
    }

    @Test
    void theDatabaseRejectsAConfirmedReservationWithoutVehicle() {
        Reservation pending = stored(newReservation());

        assertThatThrownBy(() -> forceStatus(pending, "CONFIRMED")).isInstanceOf(DataIntegrityViolationException.class);
    }

    /** Flota pudo asignar el vehículo, pero su respuesta no llegó: hay que liberar sin conocer todavía el ETag. */
    @Test
    void ifTheAssignmentAnswerIsLostTheReleaseKeyIsStoredFirstAndTheTagLater() {
        Reservation reservation = stored(newReservation());
        Instant nextAction = Instant.parse("2026-12-30T10:00:05Z");
        UUID releaseKey = UUID.randomUUID();
        VehicleAssignment requested = VehicleAssignment.request(UUID.randomUUID(), reservation.id(), nextAction);
        String tag = "\"assignment-" + requested.operationId() + "-0\"";
        assignments.add(requested);

        VehicleAssignment withoutTag = saved(requested.releaseAt(nextAction, releaseKey));
        assertThat(withoutTag.releaseKey()).isEqualTo(releaseKey);
        assertThat(withoutTag.controlTag()).isNull();

        VehicleAssignment ready = saved(withoutTag.controlTagFound(tag));
        assertThat(ready.releaseKey()).isEqualTo(releaseKey);
        assertThat(ready.controlTag()).isEqualTo(tag);

        // Desde aquí, ni un reintento ni otra orden de liberar cambian la clave o el ETag.
        VehicleAssignment retried = saved(ready.retakenUntil(nextAction.plusSeconds(5)));
        assertThat(retried.releaseAt(nextAction, UUID.randomUUID())).isSameAs(retried);
        assertThatThrownBy(() -> retried.controlTagFound("\"otro-etag\"")).isInstanceOf(TransitionRejectedException.class);
        VehicleAssignment closed = saved(retried.closed());
        assertThat(closed.releaseKey()).isEqualTo(releaseKey);
        assertThat(closed.controlTag()).isEqualTo(tag);
    }

    @Test
    void theDatabaseRejectsAnAssignmentThatCouldNotBeReleased() {
        Reservation reservation = stored(newReservation());
        assignments.add(VehicleAssignment.request(UUID.randomUUID(), reservation.id(), NOW));

        assertThatThrownBy(() -> jdbc.update("UPDATE fleet_assignments SET phase = 'ASSIGNED', next_action_at = NULL"))
                .hasMessageContaining("ck_fleet_assignments_control_tag");
        assertThatThrownBy(() -> jdbc.update("UPDATE fleet_assignments SET phase = 'RELEASE_PENDING'"))
                .hasMessageContaining("ck_fleet_assignments_release_key");
    }

    @Test
    void theAssignmentKeepsItsOperationAndIsAlsoVersioned() {
        Reservation reservation = stored(newReservation());
        Instant nextAction = Instant.parse("2026-12-30T10:00:05Z");
        VehicleAssignment requested = VehicleAssignment.request(UUID.randomUUID(), reservation.id(), nextAction);
        assignments.add(requested);

        assertThat(assignments.findByReservation(reservation.id())).contains(requested);
        assertThat(assignments.update(requested.releaseAt(nextAction, UUID.randomUUID()))).isTrue();
        assertThat(assignments.update(requested.assigned("etag"))).isFalse();
        assertThat(assignments.findByReservation(reservation.id()).orElseThrow().phase())
                .isEqualTo(AssignmentPhase.RELEASE_PENDING);
    }

    /** Todas las reservas se insertan a la vez, cada una en su conexión y transacción. */
    private void assertOneWinner(Supplier<Reservation> competitor, Conflict expected) {
        List<Callable<Optional<Conflict>>> attempts = IntStream.range(0, SIMULTANEOUS)
                .mapToObj(attempt -> competitor.get())
                .map(reservation -> (Callable<Optional<Conflict>>) () -> conflictWhenAdding(reservation)).toList();

        List<Optional<Conflict>> results = simultaneously(attempts);

        assertThat(results).filteredOn(Optional::isEmpty).hasSize(1);
        assertThat(results).filteredOn(Optional::isPresent).hasSize(SIMULTANEOUS - 1).containsOnly(Optional.of(expected));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reservations", Integer.class)).isEqualTo(1);
    }

    private static <T> List<T> simultaneously(List<Callable<T>> tasks) {
        CyclicBarrier start = new CyclicBarrier(tasks.size());
        ExecutorService threads = Executors.newFixedThreadPool(tasks.size());
        try {
            List<Future<T>> running = tasks.stream().map(task -> threads.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return task.call();
            })).toList();
            List<T> results = new ArrayList<>();
            for (Future<T> result : running) {
                results.add(result.get(20, TimeUnit.SECONDS));
            }
            return results;
        } catch (Exception failure) {
            throw new AssertionError("Una de las peticiones simultáneas ha fallado", failure);
        } finally {
            threads.shutdownNow();
        }
    }

    private void assertConflict(Reservation reservation, Conflict expected) {
        assertThat(conflictWhenAdding(reservation)).contains(expected);
    }

    private Optional<Conflict> conflictWhenAdding(Reservation reservation) {
        try {
            reservations.add(reservation);
            return Optional.empty();
        } catch (ReservationConflictException conflict) {
            return Optional.of(conflict.conflict());
        }
    }

    private Reservation stored(Reservation reservation) {
        reservations.add(reservation);
        return reservation;
    }

    private Reservation storedWithVehicle(Reservation reservation) {
        Reservation assigned = stored(reservation).vehicleAssigned(NOW);
        assertThat(reservations.update(assigned)).isTrue();
        return assigned;
    }

    /** Guarda el cambio y devuelve lo que queda en la base, como tras un reinicio. */
    private VehicleAssignment saved(VehicleAssignment changed) {
        assertThat(assignments.update(changed)).isTrue();
        VehicleAssignment stored = assignments.findByReservation(changed.reservationId()).orElseThrow();
        assertThat(stored).isEqualTo(changed);
        return stored;
    }

    private Optional<Reservation> find(Reservation reservation) {
        return reservations.findOwned(reservation.id(), reservation.userId());
    }

    /** STARTING y CONSUMED todavía no los produce ninguna operación. */
    private void forceStatus(Reservation reservation, String status) {
        jdbc.update("UPDATE reservations SET status = ? WHERE public_id = ?", status, reservation.id());
    }

    private static Reservation newReservation() {
        return newReservation(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    }

    private static Reservation newReservation(UUID user, UUID vehicle, UUID idempotencyKey) {
        return Reservation.request(UUID.randomUUID(), user, vehicle, idempotencyKey, UUID.randomUUID(), NOW,
                Duration.ofMinutes(15));
    }
}
