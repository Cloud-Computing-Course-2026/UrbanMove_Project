package com.urbanmove.reservations.domain;

import static com.urbanmove.reservations.domain.AssignmentPhase.ASSIGNED;
import static com.urbanmove.reservations.domain.AssignmentPhase.CLOSED;
import static com.urbanmove.reservations.domain.AssignmentPhase.NEEDS_REVIEW;
import static com.urbanmove.reservations.domain.AssignmentPhase.RELEASE_PENDING;
import static com.urbanmove.reservations.domain.AssignmentPhase.REQUESTED;

import com.urbanmove.reservations.domain.TransitionRejectedException.Reason;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Asignación pedida a Flota para una reserva. operationId se guarda antes de llamar, así un reintento repite
 * la misma operación. Tiene su propio estado porque la liberación puede acabar después que la reserva (ADR-14).
 *
 * <p>Flota solo reconoce una liberación repetida si llegan iguales la clave y la etiqueta. Por eso se guardan antes
 * de llamar y no cambian después.
 *
 * @param controlTag   etiqueta que devuelve Flota con la asignación. Se copia sin interpretarla; null si no se conoce
 * @param releaseKey   identifica la liberación; null hasta que se decide liberar
 * @param attempts     veces que se ha retomado en la fase actual, sin contar el primer intento
 * @param nextActionAt cuándo volver a llamar a Flota; null si no hay nada pendiente
 */
public record VehicleAssignment(UUID operationId, UUID reservationId, AssignmentPhase phase, long version,
                                String controlTag, UUID releaseKey, int attempts, Instant nextActionAt) {

    public static VehicleAssignment request(UUID operationId, UUID reservationId, Instant nextActionAt) {
        return new VehicleAssignment(operationId, reservationId, REQUESTED, 0, null, null, 0, nextActionAt);
    }

    public VehicleAssignment assigned(String newControlTag) {
        Objects.requireNonNull(newControlTag, "controlTag");
        if (phase == ASSIGNED && newControlTag.equals(controlTag)) {
            return this;
        }
        require(phase == REQUESTED);
        return movedTo(ASSIGNED, newControlTag, null, null);
    }

    /**
     * También desde REQUESTED: Flota puede haber asignado el vehículo sin que llegara la respuesta. En ese caso falta
     * la etiqueta y hay que consultarla antes de liberar. Repetirla conserva la primera clave.
     */
    public VehicleAssignment releaseAt(Instant when, UUID newReleaseKey) {
        Objects.requireNonNull(newReleaseKey, "releaseKey");
        if (phase == RELEASE_PENDING) {
            return this;
        }
        require(phase == REQUESTED || phase == ASSIGNED);
        return movedTo(RELEASE_PENDING, controlTag, newReleaseKey, when);
    }

    /** Guarda la etiqueta que faltaba para liberar. Una vez guardada no se sustituye por otra. */
    public VehicleAssignment controlTagFound(String foundTag) {
        Objects.requireNonNull(foundTag, "controlTag");
        require(phase == RELEASE_PENDING && (controlTag == null || controlTag.equals(foundTag)));
        return controlTag != null ? this : new VehicleAssignment(operationId, reservationId, phase, version + 1,
                foundTag, releaseKey, attempts, nextActionAt);
    }

    /** Flota la ha rechazado o la ha liberado. */
    public VehicleAssignment closed() {
        return phase == CLOSED ? this : finishedAs(CLOSED);
    }

    public VehicleAssignment needsReview() {
        return phase == NEEDS_REVIEW ? this : finishedAs(NEEDS_REVIEW);
    }

    /** Se retoma ahora. Si el proceso cae antes de anotar el resultado, otro la retomará en ese instante. */
    public VehicleAssignment retakenUntil(Instant when) {
        require(isWaiting());
        return new VehicleAssignment(operationId, reservationId, phase, version + 1, controlTag, releaseKey,
                attempts + 1, when);
    }

    /** Sigue sin resultado: se volverá a intentar en ese instante. */
    public VehicleAssignment postponedTo(Instant when) {
        require(isWaiting());
        return new VehicleAssignment(operationId, reservationId, phase, version + 1, controlTag, releaseKey,
                attempts, when);
    }

    private boolean isWaiting() {
        return phase == REQUESTED || phase == RELEASE_PENDING;
    }

    private VehicleAssignment finishedAs(AssignmentPhase finalPhase) {
        require(isWaiting());
        return movedTo(finalPhase, controlTag, releaseKey, null);
    }

    private VehicleAssignment movedTo(AssignmentPhase newPhase, String newControlTag, UUID newReleaseKey,
                                      Instant newNextActionAt) {
        return new VehicleAssignment(operationId, reservationId, newPhase, version + 1, newControlTag, newReleaseKey,
                0, newNextActionAt);
    }

    private static void require(boolean allowed) {
        if (!allowed) {
            throw new TransitionRejectedException(Reason.INVALID_TRANSITION);
        }
    }
}
