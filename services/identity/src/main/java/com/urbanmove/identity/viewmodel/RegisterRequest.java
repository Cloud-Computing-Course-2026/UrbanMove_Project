package com.urbanmove.identity.viewmodel;

/** Registro público: no lleva rol (si el cliente lo envía, se ignora y se asigna USER). */
public record RegisterRequest(String email, String password) {}
