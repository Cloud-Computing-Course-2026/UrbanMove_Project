package com.urbanmove.geolocation.application;

import java.util.UUID;

/** No se puede responder ni sí ni no, porque la geocerca de una zona activa no se puede leer. */
public class ParkingCheckUnavailableException extends RuntimeException {
    public ParkingCheckUnavailableException(UUID zoneId) {
        super("La geocerca de la zona activa " + zoneId + " no es válida");
    }
}
