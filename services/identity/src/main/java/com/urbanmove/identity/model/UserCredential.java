package com.urbanmove.identity.model;

public class UserCredential {
    private String email;
    private String passwordHash;
    private Role role;

    public UserCredential(String email, String passwordHash, Role role) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.role = role;
    }

    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public Role getRole() { return role; }
}
