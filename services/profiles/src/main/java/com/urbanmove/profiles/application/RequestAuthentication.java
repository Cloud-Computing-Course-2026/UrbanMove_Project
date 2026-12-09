package com.urbanmove.profiles.application;

import com.urbanmove.profiles.model.AuthenticatedUser;
import com.urbanmove.profiles.tasks.JwtVerifier;
import org.springframework.stereotype.Component;

/** Obtiene el usuario de la cabecera Authorization: extrae el Bearer y verifica el JWT. */
@Component
public class RequestAuthentication {
    private final JwtVerifier jwtVerifier;

    public RequestAuthentication(JwtVerifier jwtVerifier) {
        this.jwtVerifier = jwtVerifier;
    }

    public AuthenticatedUser authenticate(String authorizationHeader) {
        return jwtVerifier.verify(BearerTokens.extract(authorizationHeader));
    }
}
