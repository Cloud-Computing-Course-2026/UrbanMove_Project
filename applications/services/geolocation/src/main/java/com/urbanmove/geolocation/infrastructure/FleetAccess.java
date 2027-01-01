package com.urbanmove.geolocation.infrastructure;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public final class FleetAccess {
    private static final String PERMISSION = "geolocation.membership.read";
    private final JwtParser parser;

    public FleetAccess(@Value("${JWT_ISSUER:}") String issuer, @Value("${JWT_SECRET:}") String secret) {
        if (issuer.isBlank() || secret.isBlank()) {
            throw new IllegalStateException("Geolocation requires JWT_ISSUER and JWT_SECRET");
        }
        parser = Jwts.parser().sig().clear().add(Jwts.SIG.HS256).and()
                .verifyWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                .requireIssuer(issuer).requireAudience("geolocation").build();
    }

    public void requireFleet(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw unauthorized();
        }
        Claims claims;
        try {
            claims = parser.parseSignedClaims(authorization.substring(7)).getPayload();
        } catch (JwtException | IllegalArgumentException invalid) {
            throw unauthorized();
        }
        Object type = claims.get("subject_type");
        if (claims.getExpiration() == null || claims.getSubject() == null
                || !("service".equals(type) || "user".equals(type))) {
            throw unauthorized();
        }
        if (!"service".equals(type) || !"fleet".equals(claims.getSubject())
                || !(claims.get("scope") instanceof String scopes)
                || !Arrays.asList(scopes.split(" ")).contains(PERMISSION)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Fleet membership permission required");
        }
    }

    private static ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Valid Geolocation access token required");
    }
}
