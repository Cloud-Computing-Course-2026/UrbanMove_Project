package com.urbanmove.reservations.application;

import java.time.Clock;
import java.time.Duration;

/** Crea los casos de uso con las piezas que comparten, que no salen de este paquete. */
public final class ReservationUseCases {
    private final FindReservation find;
    private final CreateReservation create;
    private final ConfirmReservation confirm;
    private final CancelReservation cancel;
    private final ExpireReservations expire;
    private final ReconcileAssignments reconcile;

    public ReservationUseCases(ReservationRepository reservations, VehicleAssignmentRepository assignments,
                               ReservationEvents events, UnitOfWork unitOfWork, FleetAssignments fleet, Clock clock,
                               Duration timeToLive) {
        ReservationChanges changes = new ReservationChanges(reservations, assignments, events, unitOfWork);
        AssignmentSteps steps = new AssignmentSteps(reservations, assignments, fleet, changes, clock);
        OwnedReservationChange change = new OwnedReservationChange(reservations, changes, clock);
        find = new FindReservation(reservations, clock);
        create = new CreateReservation(reservations, assignments, changes, steps, clock, timeToLive);
        confirm = new ConfirmReservation(change, changes);
        cancel = new CancelReservation(change, changes, steps);
        expire = new ExpireReservations(reservations, changes, clock);
        reconcile = new ReconcileAssignments(assignments, steps, unitOfWork, clock);
    }

    public FindReservation find() {
        return find;
    }

    public CreateReservation create() {
        return create;
    }

    public ConfirmReservation confirm() {
        return confirm;
    }

    public CancelReservation cancel() {
        return cancel;
    }

    public ExpireReservations expire() {
        return expire;
    }

    public ReconcileAssignments reconcile() {
        return reconcile;
    }
}
