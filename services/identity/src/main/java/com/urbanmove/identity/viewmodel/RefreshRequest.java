package com.urbanmove.identity.viewmodel;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Cuerpo de /auth/refresh y /auth/logout. Un refresh token generado por el servicio mide 43 caracteres. */
public record RefreshRequest(@NotBlank @Size(max = 100) String refreshToken) {}
