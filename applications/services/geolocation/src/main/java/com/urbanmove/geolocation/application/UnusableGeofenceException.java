package com.urbanmove.geolocation.application;

/** No se puede activar una zona cuya geocerca guardada no sirve, por ejemplo una insertada a mano antes de la API. */
public class UnusableGeofenceException extends RuntimeException {
}
