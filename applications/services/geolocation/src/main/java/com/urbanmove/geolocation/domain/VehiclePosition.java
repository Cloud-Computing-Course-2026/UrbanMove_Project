package com.urbanmove.geolocation.domain;

import java.time.Instant;
import java.util.UUID;

/** Dónde estaba un vehículo en observedAt. */
public record VehiclePosition(UUID vehicleId, double latitude, double longitude, Instant observedAt) {
    public VehiclePosition {
        // Escrito en positivo para rechazar también NaN.
        if (!(Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180)) {
            throw new InvalidPositionException("coordenadas fuera de rango");
        }
    }
}
