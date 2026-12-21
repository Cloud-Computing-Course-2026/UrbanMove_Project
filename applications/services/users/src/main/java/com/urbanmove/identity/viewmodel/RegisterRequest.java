package com.urbanmove.identity.viewmodel;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Registro público: no lleva rol (si el cliente lo envía, se ignora y se asigna USER). */
public record RegisterRequest(
        @NotBlank @Email @Size(max = 254) String email,
        // BCrypt solo usa los primeros 72 bytes; el límite en bytes (acentos = 2 bytes) se comprueba en IdentityTask.
        @NotBlank @Size(min = 8, max = 72) String password) {
    /** Se recortan los espacios del email al leer el JSON, antes de validar (típico del autocompletado del móvil). */
    public RegisterRequest {
        email = email == null ? null : email.strip();
    }
}
