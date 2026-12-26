package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Fleet.*;
import java.util.UUID;

/** Each mutation commits in the owning store before returning a result. */
public interface FleetOperations {
    Result<Vehicle> register(UUID vehicleId, VehicleType type, String actor);

    default Result<Vehicle> register(UUID vehicleId, VehicleType type) {
        return register(vehicleId, type, "local");
    }
    Vehicle changeInventory(InventoryCommand command);
    java.util.List<VehicleHistory.Entry> history(UUID vehicleId, long after, int limit);
    Vehicle vehicle(UUID vehicleId);
    CatalogQuery.Page catalog(CatalogQuery query);
    Result<Assignment> claim(UUID operationId, UUID vehicleId, String actor);

    default Result<Assignment> claim(UUID operationId, UUID vehicleId) {
        return claim(operationId, vehicleId, "local");
    }
    Assignment assignment(UUID operationId, String actor);

    default Assignment assignment(UUID operationId) {
        return assignment(operationId, "local");
    }
    Assignment release(UUID operationId, String actor);

    default Assignment release(UUID operationId) {
        return release(operationId, "local");
    }
}
