package com.urbanmove.identity.viewmodel;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** En el login no se exige formato ni longitud mínima: no revelamos la política de contraseñas. */
public record LoginRequest(
        @NotBlank @Size(max = 254) String email,
        @NotBlank @Size(max = 72) String password) {
    /** Se recortan los espacios del email al leer el JSON, antes de validar (típico del autocompletado del móvil). */
    public LoginRequest {
        email = email == null ? null : email.strip();
    }
}
