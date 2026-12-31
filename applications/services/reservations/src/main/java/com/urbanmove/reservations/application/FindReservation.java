package com.urbanmove.reservations.application;

import com.urbanmove.reservations.domain.Reservation;
import java.time.Clock;
import java.util.UUID;

/** Consultas del usuario. Una reserva vencida se muestra ya caducada; guardarlo queda para quien la caduque. */
public final class FindReservation {
    private final ReservationRepository reservations;
    private final Clock clock;

    FindReservation(ReservationRepository reservations, Clock clock) {
        this.reservations = reservations;
        this.clock = clock;
    }

    /** @throws ReservationNotFoundException no existe o es de otro usuario */
    public Reservation byId(UUID id, UUID userId) {
        return reservations.findOwned(id, userId).map(found -> found.asOf(clock.instant()))
                .orElseThrow(ReservationNotFoundException::new);
    }

    /** @throws NoActiveReservationException no tiene ninguna, o la que tenía ha vencido */
    public Reservation active(UUID userId) {
        return reservations.findActive(userId).map(found -> found.asOf(clock.instant()))
                .filter(found -> found.status().isActive()).orElseThrow(NoActiveReservationException::new);
    }
}
