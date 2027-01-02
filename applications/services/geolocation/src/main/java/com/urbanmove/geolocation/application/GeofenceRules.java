package com.urbanmove.geolocation.application;

/** Puerto: lee un límite en GeoJSON. */
public interface GeofenceRules {
    /** Si describe un límite que se puede evaluar. */
    boolean isUsable(String geofence);

    /**
     * Si el punto está dentro. El borde cuenta como dentro.
     *
     * @throws UnusableGeofenceException si el límite no se puede evaluar
     */
    boolean covers(String geofence, double longitude, double latitude);
}
