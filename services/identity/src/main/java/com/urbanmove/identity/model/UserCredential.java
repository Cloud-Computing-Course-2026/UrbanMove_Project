package com.urbanmove.identity.model;

import java.util.UUID;

public class UserCredential {
    /** Identificador estable del usuario: es el que usan los demás servicios (userId), no el email. */
    private final UUID id;
    private final String email;
    private final String passwordHash;
    private final Role role;

    public UserCredential(UUID id, String email, String passwordHash, Role role) {
        this.id = id;
        this.email = email;
        this.passwordHash = passwordHash;
        this.role = role;
    }

    /** Crea un usuario nuevo con un id aleatorio (UUID v4). */
    public static UserCredential newUser(String email, String passwordHash, Role role) {
        return new UserCredential(UUID.randomUUID(), email, passwordHash, role);
    }

    public UUID getId() { return id; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public Role getRole() { return role; }
}
