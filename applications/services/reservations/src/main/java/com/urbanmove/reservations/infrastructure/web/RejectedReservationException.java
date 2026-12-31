package com.urbanmove.reservations.infrastructure.web;

import com.urbanmove.reservations.domain.CancellationReason;

/** Flota ha rechazado el vehículo. La reserva queda guardada como CANCELLED. */
class RejectedReservationException extends RuntimeException {
    private final CancellationReason reason;

    RejectedReservationException(CancellationReason reason) {
        super(reason.name());
        this.reason = reason;
    }

    CancellationReason reason() {
        return reason;
    }
}
