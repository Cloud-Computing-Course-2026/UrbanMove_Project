package com.urbanmove.reservations.application;

import com.urbanmove.reservations.domain.VehicleAssignment;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface VehicleAssignmentRepository {
    void add(VehicleAssignment assignment);

    Optional<VehicleAssignment> findByReservation(UUID reservationId);

    /**
     * Bloquea hasta el final de la transacción la que más tiempo lleva esperando una llamada a Flota.
     * Salta las que esté tratando otra réplica.
     */
    Optional<VehicleAssignment> lockNextDue(Instant now);

    /** Guarda el cambio si nadie ha modificado antes la asignación. Con false hay que volver a leerla y decidir. */
    boolean update(VehicleAssignment changed);
}
