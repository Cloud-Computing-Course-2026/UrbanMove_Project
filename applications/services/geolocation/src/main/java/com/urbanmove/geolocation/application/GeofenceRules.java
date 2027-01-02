package com.urbanmove.geolocation.application;

/** Puerto: comprueba que un GeoJSON describe un límite que se puede evaluar. */
public interface GeofenceRules {
    boolean isUsable(String geofence);
}
