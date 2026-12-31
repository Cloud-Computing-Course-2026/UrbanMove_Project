package com.urbanmove.reservations.application;

import static com.urbanmove.reservations.domain.AssignmentPhase.ASSIGNED;
import static com.urbanmove.reservations.domain.AssignmentPhase.REQUESTED;

import com.urbanmove.reservations.application.ReservationEvents.Type;
import com.urbanmove.reservations.domain.Reservation;
import com.urbanmove.reservations.domain.ReservationStatus;
import com.urbanmove.reservations.domain.VehicleAssignment;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Guarda a la vez la reserva, su asignación y su evento. Siempre escribe primero la reserva y después la asignación:
 * con el mismo orden en todas partes, dos transacciones no se bloquean entre sí.
 */
final class ReservationChanges {
    private static final int MAX_CONFLICTS = 5;

    private final ReservationRepository reservations;
    private final VehicleAssignmentRepository assignments;
    private final ReservationEvents events;
    private final UnitOfWork unitOfWork;

    ReservationChanges(ReservationRepository reservations, VehicleAssignmentRepository assignments,
                       ReservationEvents events, UnitOfWork unitOfWork) {
        this.reservations = reservations;
        this.assignments = assignments;
        this.events = events;
        this.unitOfWork = unitOfWork;
    }

    /** Si otro proceso se adelanta, repite el trabajo entero, que debe volver a leer y decidir. */
    <T> T atomically(Supplier<T> work) {
        for (int conflicts = 1; ; conflicts++) {
            try {
                return unitOfWork.call(work);
            } catch (StaleVersionException stale) {
                if (conflicts == MAX_CONFLICTS) {
                    throw stale;
                }
            }
        }
    }

    void save(Reservation before, Reservation after, Instant now) {
        if (after == before) {
            return;
        }
        if (!reservations.update(after)) {
            throw new StaleVersionException();
        }
        if (before.assignedAt() == null && after.assignedAt() != null) {
            events.append(Type.VEHICLE_RESERVED, after, now);
        } else if (after.assignedAt() != null && after.status() == ReservationStatus.CANCELLED) {
            events.append(Type.RESERVATION_CANCELLED, after, now);
        } else if (after.assignedAt() != null && after.status() == ReservationStatus.EXPIRED) {
            events.append(Type.RESERVATION_EXPIRED, after, now);
        }
    }

    void save(VehicleAssignment changed) {
        if (!assignments.update(changed)) {
            throw new StaleVersionException();
        }
    }

    /** Termina la reserva y deja anotado que hay que liberar el vehículo, aunque no se sepa si Flota lo asignó. */
    void finish(Reservation before, Reservation finished, Instant now, Instant releaseAt) {
        if (finished == before) {
            return;
        }
        save(before, finished, now);
        VehicleAssignment assignment = assignmentOf(finished);
        if (assignment.phase() == REQUESTED || assignment.phase() == ASSIGNED) {
            save(assignment.releaseAt(releaseAt, UUID.randomUUID()));
        }
    }

    void expire(Reservation due, Instant now) {
        finish(due, due.expire(now), now, now);
    }

    VehicleAssignment assignmentOf(Reservation reservation) {
        return assignments.findByReservation(reservation.id()).orElseThrow();
    }
}
