package com.urbanmove.identity.tasks.ports;

/** Puerto para crear refresh tokens opacos y calcular el hash con el que se guardan (ADR-16). */
public interface RefreshTokenSecrets {
    /** Token aleatorio que se entrega al cliente y nunca se guarda en claro. */
    String generate();

    /** Hash determinista: permite buscar el token en la base de datos sin guardarlo. */
    String hash(String rawToken);
}
