package com.urbanmove.reservations.application;

import com.urbanmove.reservations.domain.Reservation;
import java.util.UUID;

public final class ConfirmReservation {
    private final OwnedReservationChange change;
    private final ReservationChanges changes;

    ConfirmReservation(OwnedReservationChange change, ReservationChanges changes) {
        this.change = change;
        this.changes = changes;
    }

    /**
     * @throws ReservationNotFoundException no existe o es de otro usuario
     * @throws com.urbanmove.reservations.domain.TransitionRejectedException ha vencido o su estado no lo permite
     */
    public Reservation confirm(UUID id, UUID userId) {
        return change.apply(id, userId, Reservation::confirm, changes::save).reservation();
    }
}
