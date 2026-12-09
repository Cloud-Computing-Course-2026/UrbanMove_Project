package com.urbanmove.profiles;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;

/** Genera tokens con el mismo formato que Identidad (sub=userId, email, role), solo para tests. */
public final class TestTokens {
    /** Igual que en application-test.properties: no es un secreto real. */
    public static final String SECRET = "test-only-jwt-secret-not-for-real-use-0123456789";
    private static final SecretKey KEY = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

    private TestTokens() {
    }

    public static String token(UUID userId, String email, String role) {
        return signed(userId.toString(), email, role, Duration.ofMinutes(15), KEY);
    }

    public static String bearer(UUID userId, String email, String role) {
        return "Bearer " + token(userId, email, role);
    }

    public static String expired(UUID userId) {
        return signed(userId.toString(), "caducado@test.local", "USER", Duration.ofMinutes(-1), KEY);
    }

    public static String signedWithOtherKey(UUID userId) {
        SecretKey otherKey = Keys.hmacShaKeyFor("otra-clave-distinta-de-la-del-servicio-0123".getBytes(StandardCharsets.UTF_8));
        return signed(userId.toString(), "intruso@test.local", "ADMIN", Duration.ofMinutes(15), otherKey);
    }

    public static String withSubject(String subject) {
        return signed(subject, "antiguo@test.local", "USER", Duration.ofMinutes(15), KEY);
    }

    private static String signed(String subject, String email, String role, Duration ttl, SecretKey key) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(subject)
                .claim("email", email)
                .claim("role", role)
                .issuedAt(Date.from(now.minusSeconds(60)))
                .expiration(Date.from(now.plus(ttl)))
                .signWith(key)
                .compact();
    }
}
