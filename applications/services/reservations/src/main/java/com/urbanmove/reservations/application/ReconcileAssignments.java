package com.urbanmove.reservations.application;

import com.urbanmove.reservations.domain.VehicleAssignment;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/** Retoma lo que quedó a medias con Flota. Puede ejecutarse en varias réplicas a la vez. */
public final class ReconcileAssignments {
    private final VehicleAssignmentRepository assignments;
    private final AssignmentSteps steps;
    private final UnitOfWork unitOfWork;
    private final Clock clock;

    ReconcileAssignments(VehicleAssignmentRepository assignments, AssignmentSteps steps, UnitOfWork unitOfWork,
                         Clock clock) {
        this.assignments = assignments;
        this.steps = steps;
        this.unitOfWork = unitOfWork;
        this.clock = clock;
    }

    /** @return false si no quedaba nada pendiente */
    public boolean reconcileNext() {
        // Se reserva la fila en una transacción corta y se llama a Flota cuando ya ha terminado.
        Optional<VehicleAssignment> taken = unitOfWork.call(() -> {
            Instant now = clock.instant();
            return assignments.lockNextDue(now).map(due -> {
                VehicleAssignment retaken = due.retakenUntil(RetryPolicy.endOfAttempt(now));
                assignments.update(retaken);
                return retaken;
            });
        });
        taken.ifPresent(steps::advance);
        return taken.isPresent();
    }
}
