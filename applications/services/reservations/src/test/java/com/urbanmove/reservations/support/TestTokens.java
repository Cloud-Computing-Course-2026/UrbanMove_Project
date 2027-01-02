package com.urbanmove.reservations.support;

import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.SecretKey;

/** Tokens como los de Identidad, firmados con un secreto que solo existe en las pruebas. */
public final class TestTokens {
    public static final String SECRET = "test-only-jwt-secret-not-for-real-use-0123456789";
    /** El que comparte Reservas con reservation_expiry. */
    public static final String INTERNAL = "test-only-internal-token";
    public static final String ISSUER = "urbanmove-test";
    private static final SecretKey KEY = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

    private TestTokens() {
    }

    public static String validFor(UUID userId) {
        return signed(userId.toString(), Instant.now().plusSeconds(600), KEY);
    }

    public static String expiredFor(UUID userId) {
        return signed(userId.toString(), Instant.now().minusSeconds(60), KEY);
    }

    public static String signedWithAnotherKey(UUID userId) {
        SecretKey other = Keys.hmacShaKeyFor("another-secret-that-is-long-enough-0123456789".getBytes(StandardCharsets.UTF_8));
        return signed(userId.toString(), Instant.now().plusSeconds(600), other);
    }

    public static String withSubject(String subject) {
        return signed(subject, Instant.now().plusSeconds(600), KEY);
    }

    /** Tokens firmados con la clave correcta a los que solo les falla un claim del contrato. */
    public static Map<String, String> withOneWrongClaim(UUID userId) {
        return Map.of(
                "sin iss", tokenChanging(userId, "iss", null),
                "iss de otro entorno", tokenChanging(userId, "iss", "urbanmove-aws"),
                "sin aud", tokenChanging(userId, "aud", null),
                "aud de otros servicios", tokenChanging(userId, "aud", List.of("users", "history", "fleet")),
                "sin subject_type", tokenChanging(userId, "subject_type", null),
                "token de servicio", tokenChanging(userId, "subject_type", "service"));
    }

    private static String tokenChanging(UUID userId, String claim, Object value) {
        return builder(userId.toString(), Instant.now().plusSeconds(600))
                .claim(claim, value).signWith(KEY, Jwts.SIG.HS256).compact();
    }

    /** Firma correcta, pero con otro algoritmo: el contrato solo admite HS256. */
    public static String signedWithHs512(UUID userId, String longSecret) {
        return builder(userId.toString(), Instant.now().plusSeconds(600))
                .signWith(Keys.hmacShaKeyFor(longSecret.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS512).compact();
    }

    private static String signed(String subject, Instant expiresAt, SecretKey key) {
        return builder(subject, expiresAt).signWith(key, Jwts.SIG.HS256).compact();
    }

    private static JwtBuilder builder(String subject, Instant expiresAt) {
        return Jwts.builder().issuer(ISSUER).audience().add(List.of("users", "history", "fleet", "reservations", "geolocation")).and()
                .subject(subject).claim("subject_type", "user").claim("role", "USER")
                .issuedAt(Date.from(Instant.now().minusSeconds(120))).expiration(Date.from(expiresAt));
    }
}
