package com.urbanmove.identity.model;

/** Credenciales de servicio ausentes o incorrectas. Un único mensaje: no revela si falla el id o el secreto. */
public class InvalidClientException extends RuntimeException {
    public InvalidClientException() {
        super("Credenciales de servicio inválidas");
    }
}
