package com.urbanmove.geolocation.infrastructure;

import com.urbanmove.geolocation.application.GeofenceRules;
import com.urbanmove.geolocation.application.UnusableGeofenceException;
import org.springframework.stereotype.Component;

/** Usa la misma lectura que la búsqueda de Flota: lo que se acepta aquí también se puede evaluar allí. */
@Component
class JtsGeofenceRules implements GeofenceRules {
    @Override
    public boolean isUsable(String geofence) {
        try {
            parse(geofence);
            return true;
        } catch (UnusableGeofenceException invalid) {
            return false;
        }
    }

    @Override
    public boolean covers(String geofence, double longitude, double latitude) {
        return parse(geofence).covers(longitude, latitude);
    }

    private static GeoFence parse(String geofence) {
        try {
            return GeoFence.parse(geofence);
        } catch (IllegalArgumentException invalid) {
            throw new UnusableGeofenceException();
        }
    }
}
