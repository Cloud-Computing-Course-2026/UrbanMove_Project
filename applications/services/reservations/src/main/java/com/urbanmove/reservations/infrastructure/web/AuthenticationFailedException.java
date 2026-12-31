package com.urbanmove.reservations.infrastructure.web;

/** Falta el token, o es inválido o ha caducado (401). */
public class AuthenticationFailedException extends RuntimeException {
    public AuthenticationFailedException(String message) {
        super(message);
    }
}
