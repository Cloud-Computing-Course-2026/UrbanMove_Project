package com.urbanmove.geolocation.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class FleetAccessTest {
    private static final String SECRET = "test-only-geolocation-key-".repeat(3);
    private static final String SCOPE = "geolocation.membership.read";
    private final FleetAccess access = new FleetAccess("test", SECRET);

    private JwtBuilder token() {
        return Jwts.builder().issuer("test").subject("fleet").audience().add("geolocation").and()
                .expiration(Date.from(Instant.now().plusSeconds(120)))
                .claim("subject_type", "service").claim("scope", SCOPE);
    }

    private String bearer(JwtBuilder builder) {
        return "Bearer " + builder.signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)),
                Jwts.SIG.HS256).compact();
    }

    private void rejects(String header, int status) {
        assertThatThrownBy(() -> access.requireFleet(header))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode().value()).isEqualTo(status));
    }

    @Test
    void acceptsFleetWithExactScopeEntry() {
        access.requireFleet(bearer(token()));
        access.requireFleet(bearer(token().claim("scope", "other " + SCOPE)));
    }

    @Test
    void rejectsInvalidCredentials() {
        rejects(null, 401);
        rejects("Basic invalid", 401);
        rejects("Bearer invalid", 401);
        rejects(bearer(token().issuer("different")), 401);
        rejects(bearer(token().audience().clear().add("fleet").and()), 401);
        rejects(bearer(token().expiration(new Date(0))), 401);
        rejects(bearer(token().expiration(null)), 401);
        rejects(bearer(token().claim("subject_type", null)), 401);
        rejects(bearer(token().claim("subject_type", "unknown")), 401);
        rejects("Bearer " + token().signWith(Jwts.SIG.HS256.key().build()).compact(), 401);
        rejects("Bearer " + token().signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)),
                Jwts.SIG.HS512).compact(), 401);
    }

    @Test
    void deniesOtherPrincipalsAndMissingOrSimilarPermissions() {
        rejects(bearer(token().subject("reservations")), 403);
        rejects(bearer(token().claim("subject_type", "user")), 403);
        rejects(bearer(token().claim("scope", null)), 403);
        rejects(bearer(token().claim("scope", SCOPE + ".other")), 403);
    }

    @Test
    void failsClosedWithoutConfiguration() {
        assertThatThrownBy(() -> new FleetAccess("", SECRET)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new FleetAccess("test", "")).isInstanceOf(IllegalStateException.class);
    }
}
