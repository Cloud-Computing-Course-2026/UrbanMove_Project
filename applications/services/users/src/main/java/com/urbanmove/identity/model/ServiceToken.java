package com.urbanmove.identity.model;

/** Token emitido para un servicio. No hay refresh token: al caducar, el servicio pide otro. */
public record ServiceToken(String accessToken, long expiresInSeconds, String scope) {}
