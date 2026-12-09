package com.urbanmove.identity.viewmodel;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Alta de usuario con rol, solo para administradores. */
public record CreateUserRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(min = 8, max = 72) String password,
        @NotBlank String role) {
    /** Se recortan los espacios del email al leer el JSON, antes de validar (típico del autocompletado del móvil). */
    public CreateUserRequest {
        email = email == null ? null : email.strip();
    }
}
