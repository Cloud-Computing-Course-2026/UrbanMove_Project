package com.urbanmove.fleet;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Synthetic signed requests for integration tests that exercise the production interceptor. */
final class FleetTestRequests {
    static final String SECRET = UUID.randomUUID().toString();
    static final String ADMIN = UUID.randomUUID().toString();
    static final String WORKSHOP = UUID.randomUUID().toString();
    static final String ADMIN_SCOPES = "fleet.read fleet.inventory fleet.audit fleet.purchase";

    private FleetTestRequests() { }

    private static String token(String id, String type, String scopes) {
        return "Bearer " + Jwts.builder().issuer("urbanmove-local").audience().add("fleet").and()
                .subject(id).claim("subject_type", type).claim("scope", scopes)
                .issuedAt(new Date()).expiration(Date.from(Instant.now().plusSeconds(900)))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256).compact();
    }

    private static String caller(String path) {
        if (path.contains("/assignments/")) {
            return token("reservations", "service", "fleet.assign fleet.release fleet.handoff");
        }
        if (path.contains("/withdrawals/")) return token(WORKSHOP, "user", "fleet.read fleet.maintenance");
        return token(ADMIN, "user", ADMIN_SCOPES);
    }

    static MockHttpServletRequestBuilder get(String path) {
        return MockMvcRequestBuilders.get(path).header("Authorization", caller(path));
    }

    static MockHttpServletRequestBuilder put(String path) {
        return MockMvcRequestBuilders.put(path).header("Authorization", caller(path));
    }

    static MockHttpServletRequestBuilder patch(String path) {
        return patchAs(path, ADMIN);
    }

    static MockHttpServletRequestBuilder patchAs(String path, String id) {
        return MockMvcRequestBuilders.patch(path).header("Authorization", token(id, "user", ADMIN_SCOPES));
    }

    static MockHttpServletRequestBuilder release(UUID operation, String etag, UUID key) {
        return put("/api/v3/fleet/assignments/" + operation + "/release")
                .header("If-Match", etag).header("Idempotency-Key", key.toString());
    }
}
