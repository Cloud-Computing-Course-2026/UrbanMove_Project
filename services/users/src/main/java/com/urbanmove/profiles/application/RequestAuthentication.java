package com.urbanmove.profiles.application;

import com.urbanmove.profiles.model.AuthenticatedUser;
import com.urbanmove.profiles.tasks.ports.AccessTokenVerifier;
import org.springframework.stereotype.Component;

/** Obtiene el usuario de la cabecera Authorization: extrae el Bearer y verifica el JWT. */
@Component
public class RequestAuthentication {
    private final AccessTokenVerifier tokenVerifier;

    public RequestAuthentication(AccessTokenVerifier tokenVerifier) {
        this.tokenVerifier = tokenVerifier;
    }

    public AuthenticatedUser authenticate(String authorizationHeader) {
        return tokenVerifier.verify(BearerTokens.extract(authorizationHeader));
    }
}
