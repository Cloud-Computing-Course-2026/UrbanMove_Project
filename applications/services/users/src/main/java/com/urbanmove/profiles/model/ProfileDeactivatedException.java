package com.urbanmove.profiles.model;

/** El perfil está dado de baja y no se puede modificar. La API responde 409. */
public class ProfileDeactivatedException extends RuntimeException {
    public ProfileDeactivatedException() {
        super("El perfil está dado de baja");
    }
}
