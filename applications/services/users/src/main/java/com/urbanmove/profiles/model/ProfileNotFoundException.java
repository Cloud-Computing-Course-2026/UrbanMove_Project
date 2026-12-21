package com.urbanmove.profiles.model;

/** El perfil no existe. La API responde 404. */
public class ProfileNotFoundException extends RuntimeException {
    public ProfileNotFoundException(String message) {
        super(message);
    }
}
