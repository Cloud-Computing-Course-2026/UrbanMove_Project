package com.urbanmove.history.infrastructure.web;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;

/** Tokens como los de Identidad, firmados con el secreto de application-test.properties. */
final class TestTokens {
    static final String SECRET = "test-only-jwt-secret-not-for-real-use-0123456789";
    private static final SecretKey KEY = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

    private TestTokens() {
    }

    static String validFor(UUID userId) {
        return signed(userId.toString(), Instant.now().plusSeconds(600), KEY);
    }

    static String expiredFor(UUID userId) {
        return signed(userId.toString(), Instant.now().minusSeconds(60), KEY);
    }

    static String signedWithAnotherKey(UUID userId) {
        SecretKey other = Keys.hmacShaKeyFor("another-secret-that-is-long-enough-0123456789".getBytes(StandardCharsets.UTF_8));
        return signed(userId.toString(), Instant.now().plusSeconds(600), other);
    }

    static String withSubject(String subject) {
        return signed(subject, Instant.now().plusSeconds(600), KEY);
    }

    private static String signed(String subject, Instant expiresAt, SecretKey key) {
        return Jwts.builder().subject(subject).claim("role", "USER")
                .issuedAt(Date.from(Instant.now().minusSeconds(120))).expiration(Date.from(expiresAt))
                .signWith(key).compact();
    }
}
