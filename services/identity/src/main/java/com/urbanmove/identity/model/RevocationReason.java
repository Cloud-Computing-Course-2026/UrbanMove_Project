package com.urbanmove.identity.model;

/** Por qué se invalidó un refresh token. Solo ROTATED permite detectar la reutilización de un token robado. */
public enum RevocationReason {
    ROTATED,
    LOGOUT,
    REUSE_DETECTED
}
