package com.urbanmove.history.infrastructure.web;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Verifica en local los access tokens que emite Identidad (HS256 con el JWT_SECRET compartido), como Perfiles.
 * Así Historial sigue respondiendo aunque Identidad esté caída. Solo verifica: nunca firma tokens.
 * Es una copia pequeña de la de Perfiles a propósito: cada servicio se despliega y evoluciona por separado.
 */
@Component
public class JwtVerifier {
    /** HS256 exige una clave de al menos 256 bits (32 bytes); el mismo mínimo que en Identidad. */
    static final int MIN_SECRET_BYTES = 32;
    static final String INVALID_TOKEN = "Token manipulado o expirado";

    private final SecretKey key;

    /** Si falta JWT_SECRET o es corto, el servicio no arranca: mejor fallar al inicio que aceptar tokens débiles. */
    public JwtVerifier(@Value("${urbanmove.jwt.secret:}") String secret) {
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "JWT_SECRET no definido o demasiado corto: se necesitan al menos " + MIN_SECRET_BYTES + " bytes");
        }
        this.key = Keys.hmacShaKeyFor(secretBytes);
    }

    /** @return el usuario del token (claim sub); @throws AuthenticationFailedException si no es válido (401) */
    public UUID verify(String token) {
        try {
            Claims claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            return UUID.fromString(claims.getSubject());
        } catch (RuntimeException e) {
            // JwtException (firma, caducidad, formato) o IllegalArgumentException/NullPointerException (sub).
            throw new AuthenticationFailedException(INVALID_TOKEN);
        }
    }
}
