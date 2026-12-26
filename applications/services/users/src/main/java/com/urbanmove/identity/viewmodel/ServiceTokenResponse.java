package com.urbanmove.identity.viewmodel;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.urbanmove.identity.model.ServiceToken;

/** Respuesta con los nombres de OAuth 2.0 (snake_case): los mismos que usarían Keycloak o Cognito. */
public record ServiceTokenResponse(
        @JsonProperty("access_token") String accessToken,
        @JsonProperty("token_type") String tokenType,
        @JsonProperty("expires_in") long expiresIn,
        String scope) {

    public static ServiceTokenResponse from(ServiceToken token) {
        return new ServiceTokenResponse(token.accessToken(), "Bearer", token.expiresInSeconds(), token.scope());
    }
}
