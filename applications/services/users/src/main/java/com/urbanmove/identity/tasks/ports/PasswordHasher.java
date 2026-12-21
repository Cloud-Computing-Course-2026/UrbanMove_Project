package com.urbanmove.identity.tasks.ports;

/** Puerto para guardar y comprobar contraseñas sin conocer el algoritmo (ADR-16). */
public interface PasswordHasher {
    String hash(String password);

    boolean matches(String password, String hash);

    /** Longitud máxima que admite el algoritmo, en bytes UTF-8. */
    int maxPasswordBytes();

    boolean exceedsMaxLength(String password);
}
