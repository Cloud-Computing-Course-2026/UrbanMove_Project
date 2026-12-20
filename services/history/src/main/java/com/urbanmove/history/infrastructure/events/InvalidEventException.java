package com.urbanmove.history.infrastructure.events;

/** Mensaje con formato inválido: fallaría siempre, así que no se reintenta y va directo a la DLQ. */
public class InvalidEventException extends RuntimeException {
    public InvalidEventException(String message) {
        super(message);
    }
}
