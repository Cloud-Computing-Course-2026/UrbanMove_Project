package com.urbanmove.geolocation.infrastructure;

import com.urbanmove.geolocation.application.GeofenceRules;
import org.springframework.stereotype.Component;

/** Usa la misma lectura que la búsqueda de Flota: lo que se acepta aquí también se puede evaluar allí. */
@Component
class JtsGeofenceRules implements GeofenceRules {
    @Override
    public boolean isUsable(String geofence) {
        try {
            GeoFence.parse(geofence);
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
