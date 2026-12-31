package com.urbanmove.reservations.domain;

import static com.urbanmove.reservations.domain.ReservationStatus.CANCELLED;
import static com.urbanmove.reservations.domain.ReservationStatus.CONFIRMED;
import static com.urbanmove.reservations.domain.ReservationStatus.EXPIRED;
import static com.urbanmove.reservations.domain.ReservationStatus.PENDING;

import com.urbanmove.reservations.domain.TransitionRejectedException.Reason;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Reserva de un vehículo (ADR-14). Es inmutable: cada cambio devuelve otra con la versión siguiente,
 * y repetir un cambio ya hecho devuelve la misma.
 *
 * @param assignedAt cuándo se registró que Flota asignó el vehículo, o null. Se conserva al terminar la reserva
 */
public record Reservation(UUID id, UUID userId, UUID vehicleId, UUID idempotencyKey, UUID correlationId,
                          ReservationStatus status, long version, Instant createdAt, Instant expiresAt,
                          Instant assignedAt, Instant confirmedAt, Instant cancelledAt,
                          CancellationReason cancellationReason) {

    public static Reservation request(UUID id, UUID userId, UUID vehicleId, UUID idempotencyKey, UUID correlationId,
                                      Instant now, Duration timeToLive) {
        Instant createdAt = stored(now);
        return new Reservation(id, userId, vehicleId, idempotencyKey, correlationId, PENDING, 0, createdAt,
                createdAt.plus(timeToLive), null, null, null, null);
    }

    /** Flota ha asignado el vehículo. Si se rechaza, quien llama debe liberar esa asignación. */
    public Reservation vehicleAssigned(Instant now) {
        requireNotExpired(now);
        if (assignedAt != null && isOpen()) {
            return this;
        }
        require(status == PENDING);
        return changedTo(PENDING, stored(now), confirmedAt, cancelledAt, cancellationReason);
    }

    public Reservation confirm(Instant now) {
        requireNotExpired(now);
        if (status == CONFIRMED) {
            return this;
        }
        require(status == PENDING);
        if (assignedAt == null) {
            throw new TransitionRejectedException(Reason.ASSIGNMENT_PENDING);
        }
        return changedTo(CONFIRMED, assignedAt, stored(now), null, null);
    }

    public Reservation cancelByUser(Instant now) {
        if (status == CANCELLED) {
            return this;
        }
        requireNotExpired(now);
        require(isOpen());
        return changedTo(CANCELLED, assignedAt, confirmedAt, stored(now), CancellationReason.USER_REQUESTED);
    }

    /** Flota ha rechazado la asignación o no ha contestado a tiempo. */
    public Reservation cancelWithoutVehicle(CancellationReason reason, Instant now) {
        if (status == CANCELLED) {
            return this;
        }
        require(status == PENDING && assignedAt == null);
        return changedTo(CANCELLED, null, null, stored(now), reason);
    }

    public Reservation expire(Instant now) {
        if (status == EXPIRED) {
            return this;
        }
        require(isOpen());
        if (!isDue(now)) {
            throw new TransitionRejectedException(Reason.NOT_DUE);
        }
        return changedTo(EXPIRED, assignedAt, confirmedAt, null, null);
    }

    /** Cómo se ve en ese instante: si ya ha vencido, caducada, aunque todavía no se haya guardado así. */
    public Reservation asOf(Instant now) {
        return isOpen() && isDue(now) ? expire(now) : this;
    }

    /** Flota ha asignado el vehículo y la reserva sigue activa. */
    public boolean holdsVehicle() {
        return assignedAt != null && status.isActive();
    }

    /** Vence al llegar a expiresAt: en ese instante exacto gana la caducidad. */
    private boolean isDue(Instant now) {
        return !now.isBefore(expiresAt);
    }

    /** Estados que el usuario puede cancelar y que pueden caducar. STARTING no: el viaje está empezando. */
    private boolean isOpen() {
        return status == PENDING || status == CONFIRMED;
    }

    private void requireNotExpired(Instant now) {
        if (status == EXPIRED || isOpen() && isDue(now)) {
            throw new TransitionRejectedException(Reason.RESERVATION_EXPIRED);
        }
    }

    private static void require(boolean allowed) {
        if (!allowed) {
            throw new TransitionRejectedException(Reason.INVALID_TRANSITION);
        }
    }

    /** PostgreSQL guarda microsegundos: sin recortar, los instantes (y el vencimiento) cambiarían al leerlos. */
    private static Instant stored(Instant instant) {
        return instant.truncatedTo(ChronoUnit.MICROS);
    }

    private Reservation changedTo(ReservationStatus newStatus, Instant newAssignedAt, Instant newConfirmedAt,
                                  Instant newCancelledAt, CancellationReason newReason) {
        return new Reservation(id, userId, vehicleId, idempotencyKey, correlationId, newStatus, version + 1, createdAt,
                expiresAt, newAssignedAt, newConfirmedAt, newCancelledAt, newReason);
    }
}
