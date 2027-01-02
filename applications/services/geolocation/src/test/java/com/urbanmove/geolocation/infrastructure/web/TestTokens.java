package com.urbanmove.geolocation.infrastructure.web;

import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/** Tokens como los de Identidad 1.5.0 (contrato-token.md), firmados con un secreto que solo existe en las pruebas. */
final class TestTokens {
    static final String SECRET = "test-only-zones-signing-key-0123456789";
    static final String ISSUER = "urbanmove-test";
    static final String USER_SCOPE = "fleet.read geolocation.zones.read";
    static final String ADMIN_SCOPE = "fleet.read fleet.inventory fleet.audit fleet.purchase fleet.relocate "
            + "geolocation.zones.read geolocation.zones.manage";

    static final String RENTALS_SCOPE = "fleet.release fleet.start geolocation.parking.check";

    private TestTokens() {
    }

    static String user() {
        return signed(person(USER_SCOPE));
    }

    static String admin() {
        return signed(person(ADMIN_SCOPE));
    }

    static String rentals() {
        return signed(service("rentals", RENTALS_SCOPE, List.of("fleet", "geolocation")));
    }

    static JwtBuilder person(String scope) {
        return token(UUID.randomUUID().toString(), "user", scope,
                List.of("users", "history", "fleet", "reservations", "geolocation"));
    }

    static JwtBuilder service(String id, String scope, List<String> audience) {
        return token(id, "service", scope, audience);
    }

    static String signed(JwtBuilder token) {
        return token.signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256).compact();
    }

    private static JwtBuilder token(String subject, String type, String scope, List<String> audience) {
        return Jwts.builder().issuer(ISSUER).audience().add(audience).and().subject(subject)
                .claim("subject_type", type).claim("scope", scope)
                .issuedAt(Date.from(Instant.now())).expiration(Date.from(Instant.now().plusSeconds(600)));
    }
}
