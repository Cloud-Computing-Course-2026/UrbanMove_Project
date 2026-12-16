package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Fleet.Assignment;
import com.urbanmove.fleet.domain.Fleet.Vehicle;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** Outbound port. Locks last until atomic returns or rolls back. */
public interface FleetStore {
    <T> T atomic(Supplier<T> work);
    boolean insertIfAbsent(Vehicle vehicle);
    Optional<Vehicle> findVehicle(UUID id);
    Optional<Vehicle> lockVehicle(UUID id);
    void updateVehicle(Vehicle vehicle);

    // Serialize even the first request, when the assignment does not yet exist.
    void lockOperation(UUID operationId);
    Optional<Assignment> findAssignment(UUID operationId);
    void insertAssignment(Assignment assignment);
    Assignment markReleased(UUID operationId);
}
