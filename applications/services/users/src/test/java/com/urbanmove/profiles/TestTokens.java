package com.urbanmove.profiles;

import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.SecretKey;

/** Genera tokens con el mismo formato que Identidad (docs/contrato-token.md), solo para tests. */
public final class TestTokens {
    /** Igual que en application-test.properties: no es un secreto real. */
    public static final String SECRET = "test-only-jwt-secret-not-for-real-use-0123456789";
    public static final String ISSUER = "urbanmove-test";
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

    /** Tokens firmados con la clave correcta a los que solo les falla un claim del contrato. */
    public static Map<String, String> withOneWrongClaim(UUID userId) {
        return Map.of(
                "sin iss", tokenChanging(userId, "iss", null),
                "iss de otro entorno", tokenChanging(userId, "iss", "urbanmove-aws"),
                "sin aud", tokenChanging(userId, "aud", null),
                "aud de otros servicios", tokenChanging(userId, "aud", List.of("history", "fleet", "reservations")),
                "sin subject_type", tokenChanging(userId, "subject_type", null),
                "token de servicio", tokenChanging(userId, "subject_type", "service"));
    }

    private static String tokenChanging(UUID userId, String claim, Object value) {
        return builder(userId.toString(), "ana@test.local", "USER", Duration.ofMinutes(15))
                .claim(claim, value).signWith(KEY, Jwts.SIG.HS256).compact();
    }

    /** Firma correcta, pero con otro algoritmo: el contrato solo admite HS256. */
    public static String signedWithHs512(UUID userId, String longSecret) {
        return builder(userId.toString(), "ana@test.local", "USER", Duration.ofMinutes(15))
                .signWith(Keys.hmacShaKeyFor(longSecret.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS512).compact();
    }

    private static String signed(String subject, String email, String role, Duration ttl, SecretKey key) {
        return builder(subject, email, role, ttl).signWith(key, Jwts.SIG.HS256).compact();
    }

    private static JwtBuilder builder(String subject, String email, String role, Duration ttl) {
        Instant now = Instant.now();
        return Jwts.builder()
                .issuer(ISSUER)
                .audience().add(List.of("users", "history", "fleet", "reservations", "geolocation")).and()
                .claim("subject_type", "user")
                .subject(subject)
                .claim("email", email)
                .claim("role", role)
                .issuedAt(Date.from(now.minusSeconds(60)))
                .expiration(Date.from(now.plus(ttl)));
    }
}
