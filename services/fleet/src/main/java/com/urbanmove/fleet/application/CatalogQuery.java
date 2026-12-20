package com.urbanmove.fleet.application;

import com.urbanmove.fleet.domain.Fleet.Vehicle;
import com.urbanmove.fleet.domain.Fleet.VehicleType;
import java.util.List;
import java.util.UUID;

/** Optional filters are conjunctive. The continuation is exclusive, in store UUID order. */
public record CatalogQuery(Filters filters, UUID after, int limit) {
    public static final int DEFAULT_LIMIT = 25;
    public static final int MAX_LIMIT = 100;

    public CatalogQuery {
        if (limit < 1 || limit > MAX_LIMIT) throw new IllegalArgumentException("Invalid catalog limit");
    }

    public enum Status { AVAILABLE, ASSIGNED, WITHDRAWN }

    public record Filters(UUID id, VehicleType vehicleType, Status status) { }

    public record Page(List<Vehicle> items, UUID nextAfter) {
        public Page {
            items = List.copyOf(items);
        }
    }
}
