package com.urbanmove.reservations.infrastructure.web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Comprueba el token compartido con reservation_expiry, que no actúa en nombre de ningún usuario. */
@Component
class InternalTokenVerifier {
    static final class RejectedException extends RuntimeException {
    }

    private final byte[] expected;

    /** Sin token configurado el servicio no arranca: así la operación nunca queda abierta por un descuido. */
    InternalTokenVerifier(@Value("${urbanmove.internal-auth-token:}") String token) {
        if (token.isBlank()) {
            throw new IllegalStateException("URBANMOVE_INTERNAL_AUTH_TOKEN no definido");
        }
        expected = token.getBytes(StandardCharsets.UTF_8);
    }

    /** isEqual tarda lo mismo acierte o no los primeros caracteres, así que el tiempo no da pistas. equals sí las da. */
    void verify(String received) {
        if (received == null || !MessageDigest.isEqual(received.getBytes(StandardCharsets.UTF_8), expected)) {
            throw new RejectedException();
        }
    }
}
