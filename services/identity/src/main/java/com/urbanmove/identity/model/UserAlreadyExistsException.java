package com.urbanmove.identity.model;

/** Ya existe un usuario con ese email. La API lo traduce a 409 Conflict. */
public class UserAlreadyExistsException extends RuntimeException {
    public UserAlreadyExistsException() {
        super("El usuario ya existe");
    }
}
