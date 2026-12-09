package com.urbanmove.identity.viewmodel;

import com.urbanmove.identity.model.Session;

/** Formato habitual de OAuth 2.0: tokenType Bearer y expiresIn en segundos (vida del access token). */
public record AuthResponse(String accessToken, String refreshToken, String tokenType, long expiresIn) {

    public static AuthResponse from(Session session) {
        return new AuthResponse(session.accessToken(), session.refreshToken(), "Bearer", session.expiresInSeconds());
    }
}
