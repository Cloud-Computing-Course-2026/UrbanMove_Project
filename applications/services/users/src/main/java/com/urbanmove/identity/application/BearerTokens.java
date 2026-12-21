package com.urbanmove.identity.application;

import com.urbanmove.identity.model.AuthenticationFailedException;

/** Extrae el token de la cabecera "Authorization: Bearer <token>". */
final class BearerTokens {
    private static final String PREFIX = "Bearer ";

    private BearerTokens() {
    }

    /** @throws AuthenticationFailedException si falta la cabecera o no es de tipo Bearer (401) */
    static String extract(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith(PREFIX)) {
            throw new AuthenticationFailedException("Falta el token Bearer");
        }
        return authorizationHeader.substring(PREFIX.length());
    }
}
