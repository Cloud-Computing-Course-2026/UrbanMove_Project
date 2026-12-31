package com.urbanmove.reservations.infrastructure.web;

import com.urbanmove.reservations.domain.CancellationReason;
import com.urbanmove.reservations.domain.Reservation;
import com.urbanmove.reservations.domain.ReservationStatus;
import java.time.Instant;
import java.util.UUID;

/** Reserva del contrato. No muestra el usuario ni la operación de Flota. */
record ReservationResponse(UUID id, UUID vehicleId, ReservationStatus status, boolean vehicleAssigned,
                           CancellationReason cancellationReason, Instant createdAt, Instant expiresAt) {
    static ReservationResponse from(Reservation reservation) {
        return new ReservationResponse(reservation.id(), reservation.vehicleId(), reservation.status(),
                reservation.holdsVehicle(), reservation.cancellationReason(), reservation.createdAt(),
                reservation.expiresAt());
    }
}
