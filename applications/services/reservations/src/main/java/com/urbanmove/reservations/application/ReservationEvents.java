package com.urbanmove.reservations.application;

import com.urbanmove.reservations.domain.Reservation;
import java.time.Instant;

/** Puerto de la outbox: guarda el evento en la transacción en curso. Publicarlo es un paso posterior. */
public interface ReservationEvents {
    enum Type { VEHICLE_RESERVED, RESERVATION_CANCELLED, RESERVATION_EXPIRED }

    void append(Type type, Reservation reservation, Instant occurredAt);
}
