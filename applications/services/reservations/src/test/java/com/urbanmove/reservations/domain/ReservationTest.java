package com.urbanmove.reservations.domain;

import static com.urbanmove.reservations.domain.CancellationReason.FLEET_UNAVAILABLE;
import static com.urbanmove.reservations.domain.CancellationReason.USER_REQUESTED;
import static com.urbanmove.reservations.domain.ReservationStatus.CANCELLED;
import static com.urbanmove.reservations.domain.ReservationStatus.CONFIRMED;
import static com.urbanmove.reservations.domain.ReservationStatus.EXPIRED;
import static com.urbanmove.reservations.domain.ReservationStatus.PENDING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.urbanmove.reservations.domain.TransitionRejectedException.Reason;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Transiciones del ADR-14. El instante se pasa siempre como dato, así cada prueba controla el reloj. */
class ReservationTest {
    private static final Instant START = Instant.parse("2026-12-30T10:00:00Z");
    private static final Instant EXPIRY = START.plus(Duration.ofMinutes(15));
    private static final Instant JUST_BEFORE = EXPIRY.minusNanos(1);

    @Test
    void startsPendingWithoutVehicleAndWithASingleExpiry() {
        Reservation reservation = pending();

        assertThat(reservation.status()).isEqualTo(PENDING);
        assertThat(reservation.version()).isZero();
        assertThat(reservation.assignedAt()).isNull();
        assertThat(reservation.expiresAt()).isEqualTo(EXPIRY);
    }

    @Test
    void confirmsAnAssignedReservationWithoutExtendingIt() {
        Reservation confirmed = assigned().confirm(START.plusSeconds(60));

        assertThat(confirmed.status()).isEqualTo(CONFIRMED);
        assertThat(confirmed.version()).isEqualTo(2);
        assertThat(confirmed.confirmedAt()).isEqualTo(START.plusSeconds(60));
        assertThat(confirmed.expiresAt()).isEqualTo(EXPIRY);
    }

    @Test
    void cannotConfirmUntilFleetAssignsTheVehicle() {
        assertThat(rejection(pending(), reservation -> reservation.confirm(START))).isEqualTo(Reason.ASSIGNMENT_PENDING);
    }

    @Test
    void theUserCanCancelBeforeAndAfterConfirming() {
        for (Reservation open : new Reservation[]{pending(), assigned(), confirmed()}) {
            Reservation cancelled = open.cancelByUser(START.plusSeconds(90));

            assertThat(cancelled.status()).isEqualTo(CANCELLED);
            assertThat(cancelled.cancellationReason()).isEqualTo(USER_REQUESTED);
            assertThat(cancelled.version()).isEqualTo(open.version() + 1);
            assertThat(cancelled.assignedAt()).isEqualTo(open.assignedAt());
        }
    }

    @Test
    void onlyAReservationWithoutVehicleIsCancelledBecauseOfFleet() {
        assertThat(pending().cancelWithoutVehicle(FLEET_UNAVAILABLE, START).cancellationReason())
                .isEqualTo(FLEET_UNAVAILABLE);
        assertThat(rejection(assigned(), reservation -> reservation.cancelWithoutVehicle(FLEET_UNAVAILABLE, START)))
                .isEqualTo(Reason.INVALID_TRANSITION);
    }

    @Test
    void justBeforeTheExpiryTheUserStillWins() {
        assertThat(assigned().confirm(JUST_BEFORE).status()).isEqualTo(CONFIRMED);
        assertThat(confirmed().cancelByUser(JUST_BEFORE).status()).isEqualTo(CANCELLED);
        assertThat(pending().vehicleAssigned(JUST_BEFORE).assignedAt()).isNotNull();
        assertThat(rejection(assigned(), reservation -> reservation.expire(JUST_BEFORE))).isEqualTo(Reason.NOT_DUE);
    }

    @Test
    void atTheExactExpiryAndLaterTheExpiryWins() {
        for (Instant now : new Instant[]{EXPIRY, EXPIRY.plusSeconds(1)}) {
            assertThat(rejection(assigned(), reservation -> reservation.confirm(now))).isEqualTo(Reason.RESERVATION_EXPIRED);
            assertThat(rejection(confirmed(), reservation -> reservation.confirm(now))).isEqualTo(Reason.RESERVATION_EXPIRED);
            assertThat(rejection(confirmed(), reservation -> reservation.cancelByUser(now)))
                    .isEqualTo(Reason.RESERVATION_EXPIRED);
            assertThat(rejection(pending(), reservation -> reservation.vehicleAssigned(now)))
                    .isEqualTo(Reason.RESERVATION_EXPIRED);
            for (Reservation open : new Reservation[]{pending(), assigned(), confirmed()}) {
                assertThat(open.expire(now).status()).isEqualTo(EXPIRED);
            }
        }
    }

    @Test
    void repeatingAFinishedChangeReturnsTheSameReservation() {
        Reservation confirmed = confirmed();
        Reservation cancelled = confirmed.cancelByUser(START.plusSeconds(90));
        Reservation expired = confirmed.expire(EXPIRY);

        assertThat(confirmed.vehicleAssigned(START.plusSeconds(90))).isSameAs(confirmed);
        assertThat(confirmed.confirm(START.plusSeconds(90))).isSameAs(confirmed);
        assertThat(cancelled.cancelByUser(EXPIRY)).isSameAs(cancelled);
        assertThat(expired.expire(EXPIRY.plusSeconds(60))).isSameAs(expired);
    }

    @Test
    void aFinishedReservationIsNeverReopened() {
        Reservation cancelled = assigned().cancelByUser(START);
        Reservation expired = assigned().expire(EXPIRY);

        assertThat(rejection(cancelled, reservation -> reservation.confirm(START))).isEqualTo(Reason.INVALID_TRANSITION);
        assertThat(rejection(cancelled, reservation -> reservation.vehicleAssigned(START)))
                .isEqualTo(Reason.INVALID_TRANSITION);
        assertThat(rejection(cancelled, reservation -> reservation.expire(EXPIRY))).isEqualTo(Reason.INVALID_TRANSITION);
        assertThat(rejection(expired, reservation -> reservation.confirm(START))).isEqualTo(Reason.RESERVATION_EXPIRED);
        assertThat(rejection(expired, reservation -> reservation.cancelByUser(START)))
                .isEqualTo(Reason.RESERVATION_EXPIRED);
    }

    @ParameterizedTest
    @EnumSource(names = {"STARTING", "CONSUMED"})
    void aReservationInUseIsNeitherCancelledNorExpired(ReservationStatus inUse) {
        Reservation reservation = withStatus(confirmed(), inUse);

        assertThat(rejection(reservation, current -> current.cancelByUser(EXPIRY))).isEqualTo(Reason.INVALID_TRANSITION);
        assertThat(rejection(reservation, current -> current.expire(EXPIRY))).isEqualTo(Reason.INVALID_TRANSITION);
    }

    private static Reservation pending() {
        return Reservation.request(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), START, Duration.ofMinutes(15));
    }

    private static Reservation assigned() {
        return pending().vehicleAssigned(START);
    }

    private static Reservation confirmed() {
        return assigned().confirm(START);
    }

    private static Reservation withStatus(Reservation from, ReservationStatus status) {
        return new Reservation(from.id(), from.userId(), from.vehicleId(), from.idempotencyKey(), from.correlationId(),
                status, from.version(), from.createdAt(), from.expiresAt(), from.assignedAt(), from.confirmedAt(),
                from.cancelledAt(), from.cancellationReason());
    }

    private static Reason rejection(Reservation reservation, UnaryOperator<Reservation> change) {
        return catchThrowableOfType(() -> change.apply(reservation), TransitionRejectedException.class).reason();
    }
}
