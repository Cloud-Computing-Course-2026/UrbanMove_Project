package com.urbanmove.geolocation.domain;

/** Los datos de la zona no son válidos. El mensaje se puede enseñar al cliente. */
public class InvalidZoneException extends RuntimeException {
    public InvalidZoneException(String message) {
        super(message);
    }
}
