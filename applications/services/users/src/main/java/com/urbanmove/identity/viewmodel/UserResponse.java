package com.urbanmove.identity.viewmodel;

import com.urbanmove.identity.model.UserCredential;
import java.util.UUID;

/** Usuario creado (sin hash de contraseña, por supuesto). */
public record UserResponse(UUID userId, String email, String role) {
    public static UserResponse from(UserCredential user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getRole().name());
    }
}
