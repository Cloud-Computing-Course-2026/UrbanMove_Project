package com.urbanmove.profiles.model;

import java.util.UUID;

/** Usuario extraído de un JWT de Identidad ya verificado (firma y caducidad). */
public record AuthenticatedUser(UUID userId, String email, Role role) {

    /** Regla de acceso a un perfil: su propietario o un ADMIN. Todo lo demás se deniega. */
    public boolean canAccessProfileOf(UUID profileUserId) {
        return userId.equals(profileUserId) || role == Role.ADMIN;
    }
}
