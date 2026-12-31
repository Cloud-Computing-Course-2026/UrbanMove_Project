package com.urbanmove.reservations.application;

import com.urbanmove.reservations.domain.Reservation;
import java.util.UUID;

/** Cancela y, ya guardado, intenta liberar el vehículo una vez. Ese intento no cambia lo que ve el usuario. */
public final class CancelReservation {
    private final OwnedReservationChange change;
    private final ReservationChanges changes;
    private final AssignmentSteps steps;

    CancelReservation(OwnedReservationChange change, ReservationChanges changes, AssignmentSteps steps) {
        this.change = change;
        this.changes = changes;
        this.steps = steps;
    }

    /**
     * @throws ReservationNotFoundException no existe o es de otro usuario
     * @throws com.urbanmove.reservations.domain.TransitionRejectedException ha vencido o su estado no lo permite
     */
    public Reservation cancel(UUID id, UUID userId) {
        OwnedReservationChange.Result result = change.apply(id, userId, Reservation::cancelByUser,
                (before, after, now) -> changes.finish(before, after, now, RetryPolicy.endOfAttempt(now)));
        if (result.changed()) {
            steps.tryNow(changes.assignmentOf(result.reservation()));
        }
        return result.reservation();
    }
}
