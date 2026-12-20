package com.urbanmove.history.application;

/** Página o tamaño de página fuera de los límites permitidos (400). */
public class InvalidPageRequestException extends RuntimeException {
    public InvalidPageRequestException(String message) {
        super(message);
    }
}
