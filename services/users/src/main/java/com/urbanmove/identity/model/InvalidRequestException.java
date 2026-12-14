package com.urbanmove.identity.model;

/** Datos de entrada que no superan una regla de negocio (p. ej. rol inexistente). La API responde 400. */
public class InvalidRequestException extends RuntimeException {
    public InvalidRequestException(String message) {
        super(message);
    }
}
