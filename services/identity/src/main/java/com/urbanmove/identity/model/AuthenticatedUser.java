package com.urbanmove.identity.model;

import java.util.UUID;

/** Datos de un usuario extraídos de un token JWT ya validado (firma y expiración). */
public record AuthenticatedUser(UUID userId, String email, Role role) {}
