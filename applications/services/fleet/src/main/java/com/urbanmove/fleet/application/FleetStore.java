package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Fleet.Activity;
import com.urbanmove.fleet.domain.Fleet.Assignment;
import com.urbanmove.fleet.domain.Fleet.Vehicle;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/** Outbound port. Locks last until atomic returns or rolls back. */
public interface FleetStore extends VehicleHistory {
    /** Visible matches ordered by UUID after the exclusive boundary, up to fetchSize. */
    List<Vehicle> search(CatalogQuery.Filters filters, UUID after, int fetchSize);

    <T> T atomic(Supplier<T> work);
    boolean insertIfAbsent(Vehicle vehicle);
    Optional<Vehicle> findVehicle(UUID id);
    Optional<Vehicle> lockVehicle(UUID id);
    void updateVehicle(Vehicle vehicle);
    Activity activity(UUID vehicleId);
    /** Bind the order once, even across different assets and after return. */
    boolean startWithdrawal(UUID vehicleId, UUID workOrderId);
    void finishWithdrawal(UUID vehicleId, UUID workOrderId);
    Optional<Vehicle> replay(InventoryCommand command);
    void recordChange(InventoryCommand command, Vehicle result);

    // Serialize even the first request, when the assignment does not yet exist.
    void lockOperation(UUID operationId);
    Optional<Assignment> findAssignment(UUID operationId);
    void insertAssignment(Assignment assignment);
    Assignment markReleased(UUID operationId);
}
