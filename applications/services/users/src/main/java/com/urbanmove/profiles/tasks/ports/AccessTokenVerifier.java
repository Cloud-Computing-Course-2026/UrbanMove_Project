package com.urbanmove.profiles.tasks.ports;

import com.urbanmove.profiles.model.AuthenticatedUser;
import com.urbanmove.profiles.model.AuthenticationFailedException;

/** Puerto para verificar los access tokens de Identidad: Perfiles no depende de la librería JWT (ADR-16). */
public interface AccessTokenVerifier {
    /** @throws AuthenticationFailedException si el token no es válido (401) */
    AuthenticatedUser verify(String token);
}
