package com.urbanmove.reservations.application;

import com.urbanmove.reservations.domain.VehicleAssignment;
import java.util.Optional;
import java.util.UUID;

public interface VehicleAssignmentRepository {
    void add(VehicleAssignment assignment);

    Optional<VehicleAssignment> findByReservation(UUID reservationId);

    /** Guarda el cambio si nadie ha modificado antes la asignación. Con false hay que volver a leerla y decidir. */
    boolean update(VehicleAssignment changed);
}
