package com.urbanmove.reservations.application;

import static com.urbanmove.reservations.domain.AssignmentPhase.RELEASE_PENDING;
import static com.urbanmove.reservations.domain.AssignmentPhase.REQUESTED;

import com.urbanmove.reservations.application.FleetAnswer.Kind;
import com.urbanmove.reservations.domain.CancellationReason;
import com.urbanmove.reservations.domain.Reservation;
import com.urbanmove.reservations.domain.VehicleAssignment;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Da un paso con Flota, asignar o liberar, y guarda el resultado. Lo usan las peticiones del usuario y el
 * reconciliador. La llamada va siempre entre dos transacciones, nunca dentro de una.
 */
final class AssignmentSteps {
    private static final Logger LOG = System.getLogger(AssignmentSteps.class.getName());

    private final ReservationRepository reservations;
    private final VehicleAssignmentRepository assignments;
    private final FleetAssignments fleet;
    private final ReservationChanges changes;
    private final Clock clock;

    AssignmentSteps(ReservationRepository reservations, VehicleAssignmentRepository assignments, FleetAssignments fleet,
                    ReservationChanges changes, Clock clock) {
        this.reservations = reservations;
        this.assignments = assignments;
        this.fleet = fleet;
        this.changes = changes;
        this.clock = clock;
    }

    /** Un único intento tras guardar. Lo guardado ya es válido: si algo falla, sigue el reconciliador. */
    void tryNow(VehicleAssignment assignment) {
        try {
            advance(assignment);
        } catch (RuntimeException failure) {
            LOG.log(Level.WARNING, "Operación {0} pendiente del reconciliador ({1})", assignment.operationId(),
                    failure.getClass().getSimpleName());
        }
    }

    void advance(VehicleAssignment assignment) {
        Reservation reservation = reservations.findById(assignment.reservationId()).orElseThrow();
        if (assignment.phase() == REQUESTED) {
            claim(assignment, reservation);
        } else if (assignment.phase() == RELEASE_PENDING) {
            release(assignment, reservation);
        }
    }

    private void claim(VehicleAssignment assignment, Reservation reservation) {
        boolean inTime = clock.instant().isBefore(RetryPolicy.claimDeadline(reservation));
        FleetAnswer answer = inTime ? fleet.claim(assignment.operationId(), reservation.vehicleId())
                : FleetAnswer.of(Kind.NO_ANSWER);
        changes.atomically(() -> {
            // Se vuelve a leer: el usuario puede haber cancelado mientras Flota contestaba.
            Reservation current = reservations.findById(reservation.id()).orElseThrow();
            applyClaim(current, changes.assignmentOf(current), answer, clock.instant());
            return null;
        });
    }

    private void applyClaim(Reservation reservation, VehicleAssignment assignment, FleetAnswer answer,
                            Instant now) {
        if (assignment.phase() != REQUESTED) {
            rememberTag(assignment, answer);
            return;
        }
        switch (answer.kind()) {
            case ASSIGNED -> applyAssigned(reservation, assignment, answer, now);
            case VEHICLE_UNAVAILABLE ->
                    applyRejection(reservation, assignment, CancellationReason.VEHICLE_UNAVAILABLE, now);
            case NOT_FOUND ->
                    applyRejection(reservation, assignment, CancellationReason.VEHICLE_NOT_FOUND, now);
            case NO_ANSWER -> applyNoAnswer(reservation, assignment, now);
            default -> {
                changes.save(reservation, reservation.cancelWithoutVehicle(CancellationReason.FLEET_UNAVAILABLE, now), now);
                changes.save(assignment.needsReview());
                warnReview(assignment);
            }
        }
    }

    private void applyAssigned(Reservation reservation, VehicleAssignment assignment, FleetAnswer answer, Instant now) {
        if (now.isBefore(reservation.expiresAt())) {
            changes.save(reservation, reservation.vehicleAssigned(now), now);
            changes.save(assignment.assigned(answer.controlTag()));
        } else {
            changes.expire(reservation, now);
            rememberTag(changes.assignmentOf(reservation), answer);
        }
    }

    /** Si ya se había pedido antes, aquella petición aún podría llegar a Flota: se comprueba y se libera. */
    private void applyRejection(Reservation reservation, VehicleAssignment assignment, CancellationReason reason,
                                Instant now) {
        Reservation cancelled = reservation.cancelWithoutVehicle(reason, now);
        if (assignment.attempts() > 0) {
            changes.finish(reservation, cancelled, now, now);
        } else {
            changes.save(reservation, cancelled, now);
            changes.save(assignment.closed());
        }
    }

    private void applyNoAnswer(Reservation reservation, VehicleAssignment assignment, Instant now) {
        Instant deadline = RetryPolicy.claimDeadline(reservation);
        if (now.isBefore(deadline)) {
            Instant next = RetryPolicy.next(now, assignment.attempts());
            changes.save(assignment.postponedTo(next.isBefore(deadline) ? next : deadline));
        } else {
            changes.finish(reservation, reservation.cancelWithoutVehicle(CancellationReason.FLEET_UNAVAILABLE, now),
                    now, now);
        }
    }

    /** Flota confirma tarde: la reserva no se reabre y la etiqueta sirve para liberar. */
    private void rememberTag(VehicleAssignment assignment, FleetAnswer answer) {
        if (assignment.phase() == RELEASE_PENDING && assignment.controlTag() == null && answer.kind() == Kind.ASSIGNED) {
            changes.save(assignment.controlTagFound(answer.controlTag()));
        } else if (assignment.controlTag() == null && answer.kind() == Kind.ASSIGNED) {
            warnReview(assignment); // Ya se había dado por cerrada: nadie más va a liberar ese vehículo.
        }
    }

    private void release(VehicleAssignment assignment, Reservation reservation) {
        VehicleAssignment ready = assignment;
        if (assignment.controlTag() == null) {
            FleetAnswer found = fleet.find(assignment.operationId());
            if (found.kind() != Kind.ASSIGNED) {
                applyRelease(assignment, reservation, found);
                return;
            }
            ready = assignment.controlTagFound(found.controlTag());
            if (!assignments.update(ready)) {
                return; // La ha cambiado otro proceso. Sigue pendiente y se retomará.
            }
        }
        UUID operationId = ready.operationId();
        applyRelease(ready, reservation, fleet.release(operationId, ready.controlTag(), ready.releaseKey()));
    }

    private void applyRelease(VehicleAssignment assignment, Reservation reservation, FleetAnswer answer) {
        Instant now = clock.instant();
        VehicleAssignment postponed = assignment.postponedTo(RetryPolicy.next(now, assignment.attempts()));
        VehicleAssignment next = switch (answer.kind()) {
            case RELEASED -> assignment.closed();
            case NOT_FOUND -> now.isBefore(RetryPolicy.notFoundIsFinalAt(reservation)) ? postponed : assignment.closed();
            case NO_ANSWER -> postponed;
            default -> assignment.needsReview();
        };
        // Si otro proceso la ha cambiado, no se pisa: repetir la misma liberación no tiene más efecto.
        if (assignments.update(next) && answer.kind() == Kind.UNEXPECTED) {
            warnReview(assignment);
        }
    }

    private static void warnReview(VehicleAssignment assignment) {
        LOG.log(Level.ERROR, "La operación {0} de Flota necesita revisión", assignment.operationId());
    }
}
