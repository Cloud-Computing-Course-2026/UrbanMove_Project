package com.urbanmove.identity.viewmodel;

import com.urbanmove.identity.model.AuthenticatedUser;
import java.util.UUID;

/** Respuesta de /auth/verify: quién es el portador del token. userId es el identificador que usan los demás servicios. */
public record VerifyResponse(UUID userId, String email, String role) {
    public static VerifyResponse from(AuthenticatedUser user) {
        return new VerifyResponse(user.userId(), user.email(), user.role().name());
    }
}
