package com.urbanmove.reservations.application;

import com.urbanmove.reservations.domain.Reservation;
import com.urbanmove.reservations.domain.VehicleAssignment;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Guarda la reserva y la operación, y después pide el vehículo a Flota. */
public final class CreateReservation {
    /** @param replayed la clave ya se había usado: es la reserva de entonces, en su estado actual */
    public record Result(Reservation reservation, boolean replayed) {
    }

    private final ReservationRepository reservations;
    private final VehicleAssignmentRepository assignments;
    private final ReservationChanges changes;
    private final AssignmentSteps steps;
    private final Clock clock;
    private final Duration timeToLive;

    CreateReservation(ReservationRepository reservations, VehicleAssignmentRepository assignments,
                      ReservationChanges changes, AssignmentSteps steps, Clock clock, Duration timeToLive) {
        this.reservations = reservations;
        this.assignments = assignments;
        this.changes = changes;
        this.steps = steps;
        this.clock = clock;
        this.timeToLive = timeToLive;
    }

    /**
     * Con Flota caída devuelve la reserva PENDING y sin vehículo. Con un rechazo, CANCELLED y su motivo.
     *
     * @throws ReservationConflictException  el usuario o el vehículo ya tienen una reserva activa
     * @throws IdempotencyKeyReusedException la clave se usó con otro vehículo
     */
    public Result create(UUID userId, UUID vehicleId, UUID idempotencyKey, UUID correlationId) {
        Optional<Result> previous = replay(userId, vehicleId, idempotencyKey);
        if (previous.isPresent()) {
            return previous.get();
        }
        expireDue(userId, vehicleId);
        Instant now = clock.instant();
        Reservation reservation = Reservation.request(UUID.randomUUID(), userId, vehicleId, idempotencyKey,
                correlationId, now, timeToLive);
        VehicleAssignment assignment = VehicleAssignment.request(UUID.randomUUID(), reservation.id(),
                RetryPolicy.endOfAttempt(now));
        try {
            changes.atomically(() -> {
                reservations.add(reservation);
                assignments.add(assignment);
                return null;
            });
        } catch (ReservationConflictException conflict) {
            // Dos peticiones simultáneas con la misma clave: la que pierde devuelve la reserva de la otra.
            return replay(userId, vehicleId, idempotencyKey).orElseThrow(() -> conflict);
        }
        steps.tryNow(assignment);
        return new Result(reservations.findById(reservation.id()).orElseThrow(), false);
    }

    private Optional<Result> replay(UUID userId, UUID vehicleId, UUID idempotencyKey) {
        return reservations.findByIdempotencyKey(userId, idempotencyKey).map(existing -> {
            if (!existing.vehicleId().equals(vehicleId)) {
                throw new IdempotencyKeyReusedException();
            }
            return new Result(existing.asOf(clock.instant()), true);
        });
    }

    /** Sin esto, una reserva vencida seguiría bloqueando al usuario o al vehículo hasta que pasara la Lambda. */
    private void expireDue(UUID userId, UUID vehicleId) {
        List<Reservation> dueOfVehicle = changes.atomically(() -> {
            Instant now = clock.instant();
            List<Reservation> due = reservations.findDue(userId, vehicleId, now);
            due.forEach(reservation -> changes.finish(reservation, reservation.expire(now), now,
                    reservation.vehicleId().equals(vehicleId) ? RetryPolicy.endOfAttempt(now) : now));
            return due.stream().filter(reservation -> reservation.vehicleId().equals(vehicleId)).toList();
        });
        // Se va a pedir ese vehículo ahora. Si la liberación falla, Flota lo rechazará y seguirá el reconciliador.
        dueOfVehicle.forEach(expired -> steps.tryNow(changes.assignmentOf(expired)));
    }
}
