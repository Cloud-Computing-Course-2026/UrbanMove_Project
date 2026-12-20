package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Fleet.*;
import java.util.UUID;

/** Each mutation commits in the owning store before returning a result. */
public interface FleetOperations {
    Result<Vehicle> register(UUID vehicleId, VehicleType type);
    Vehicle changeInventory(InventoryCommand command);
    Vehicle vehicle(UUID vehicleId);
    CatalogQuery.Page catalog(CatalogQuery query);
    Result<Assignment> claim(UUID operationId, UUID vehicleId);
    Assignment assignment(UUID operationId);
    Assignment release(UUID operationId);
}
