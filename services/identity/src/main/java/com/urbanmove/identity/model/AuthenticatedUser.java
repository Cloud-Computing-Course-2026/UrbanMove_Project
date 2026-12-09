package com.urbanmove.identity.model;

/** Datos de un usuario extraídos de un token JWT ya validado (firma y expiración). */
public record AuthenticatedUser(String email, Role role) {}
