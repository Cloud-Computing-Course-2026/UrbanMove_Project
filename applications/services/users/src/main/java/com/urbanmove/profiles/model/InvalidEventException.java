package com.urbanmove.profiles.model;

/** Mensaje que nunca se podrá procesar (mal formado o de otro tipo): va directo a la DLQ, sin reintentos. */
public class InvalidEventException extends RuntimeException {
    public InvalidEventException(String message) {
        super(message);
    }
}
