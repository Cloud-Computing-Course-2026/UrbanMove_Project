package com.urbanmove.identity.model;

/** Resultado de iniciar o renovar una sesión: access token (JWT corto) + refresh token (opaco, largo). */
public record Session(String accessToken, String refreshToken, long expiresInSeconds) {}
