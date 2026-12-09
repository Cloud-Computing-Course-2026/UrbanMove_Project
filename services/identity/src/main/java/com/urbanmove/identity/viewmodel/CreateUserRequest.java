package com.urbanmove.identity.viewmodel;

/** Alta de usuario con rol, solo para administradores. */
public record CreateUserRequest(String email, String password, String role) {}
