package com.urbanmove.geolocation.infrastructure.events;

/** Mensaje que no cumple el contrato: fallaría siempre, así que no se reintenta y va directo a la DLQ. */
class InvalidEventException extends RuntimeException {
    InvalidEventException(String message) {
        super(message);
    }
}
