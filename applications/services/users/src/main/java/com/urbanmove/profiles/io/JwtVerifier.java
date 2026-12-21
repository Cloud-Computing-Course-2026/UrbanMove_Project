package com.urbanmove.profiles.io;

import com.urbanmove.profiles.model.AuthenticatedUser;
import com.urbanmove.profiles.model.AuthenticationFailedException;
import com.urbanmove.profiles.model.Role;
import com.urbanmove.profiles.tasks.ports.AccessTokenVerifier;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Verifica en local los access tokens que emite Identidad (HS256 con el JWT_SECRET compartido).
 * Solo verifica: Perfiles nunca firma tokens ni gestiona sesiones (enunciado, p. 4).
 * Verificar aquí y no llamar a /auth/verify en cada petición hace que Perfiles siga respondiendo aunque
 * Identidad esté caída (teorema CAP: "durante el corte, ¿esperar o responder?", Bases de datos p. 90-93).
 */
@Component
public class JwtVerifier implements AccessTokenVerifier {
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

    /** @throws AuthenticationFailedException si la firma, la caducidad, el sub o el rol no son válidos (401) */
    @Override
    public AuthenticatedUser verify(String token) {
        try {
            Claims claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            return new AuthenticatedUser(
                    UUID.fromString(claims.getSubject()),
                    claims.get("email", String.class),
                    Role.valueOf(claims.get("role", String.class)));
        } catch (RuntimeException e) {
            // JwtException (firma, caducidad, formato), IllegalArgumentException/NullPointerException (sub o rol).
            throw new AuthenticationFailedException(INVALID_TOKEN);
        }
    }
}
