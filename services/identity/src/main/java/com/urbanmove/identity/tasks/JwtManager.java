package com.urbanmove.identity.tasks;

import com.urbanmove.identity.model.AuthenticatedUser;
import com.urbanmove.identity.model.Role;
import com.urbanmove.identity.model.UserCredential;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

@Component
public class JwtManager {
    /** HS256 exige una clave de al menos 256 bits (32 bytes). */
    static final int MIN_SECRET_BYTES = 32;

    private final SecretKey key;

    /**
     * El secreto llega de la variable de entorno JWT_SECRET (ver application.properties).
     * Si falta o es corto, el servicio no arranca: es preferible fallar al inicio que firmar tokens con una clave débil.
     */
    public JwtManager(@Value("${urbanmove.jwt.secret:}") String secret) {
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "JWT_SECRET no definido o demasiado corto: se necesitan al menos " + MIN_SECRET_BYTES + " bytes");
        }
        this.key = Keys.hmacShaKeyFor(secretBytes);
    }

    public String generateToken(UserCredential user) {
        return Jwts.builder()
                .subject(user.getId().toString())          // sub = userId (UUID): identificador estable
                .claim("email", user.getEmail())
                .claim("role", user.getRole().name())
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 86400000)) // Expira en 1 día
                .signWith(key)
                .compact();
    }

    /**
     * Comprueba firma y expiración; lanza una excepción si el token no es válido
     * (también si el sub no es un UUID, p. ej. tokens antiguos que llevaban el email en sub).
     */
    public AuthenticatedUser validate(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        return new AuthenticatedUser(
                UUID.fromString(claims.getSubject()),
                claims.get("email", String.class),
                Role.valueOf(claims.get("role", String.class)));
    }
}
