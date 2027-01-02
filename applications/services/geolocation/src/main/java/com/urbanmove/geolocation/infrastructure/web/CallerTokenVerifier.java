package com.urbanmove.geolocation.infrastructure.web;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Verifica en local los tokens que emite Identidad (HS256 con el JWT_SECRET compartido), como Reservas.
 * Solo dice quién llama: si puede usar la operación lo decide CallerAccess. La consulta de Flota la valida FleetAccess.
 */
@Component
class CallerTokenVerifier {
    /** Nombre de este servicio en el claim aud. */
    private static final String AUDIENCE = "geolocation";

    private final SecretKey key;
    private final String issuer;

    /** FleetAccess ya impide arrancar sin estas dos variables. */
    CallerTokenVerifier(@Value("${JWT_ISSUER:}") String issuer, @Value("${JWT_SECRET:}") String secret) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.issuer = issuer;
    }

    Caller verify(String token) {
        try {
            Claims claims = Jwts.parser()
                    .sig().clear().add(Jwts.SIG.HS256).and() // solo HS256: no se acepta el algoritmo que diga el token
                    .verifyWith(key)
                    .requireIssuer(issuer)
                    .requireAudience(AUDIENCE)
                    .build().parseSignedClaims(token).getPayload();
            if (claims.getExpiration() == null) {
                throw new AuthenticationFailedException();
            }
            Caller.Type type = type(claims.get("subject_type", String.class));
            String id = type == Caller.Type.USER ? UUID.fromString(claims.getSubject()).toString()
                    : Objects.requireNonNull(claims.getSubject());
            return new Caller(type, id, permissions(claims.get("scope", String.class)));
        } catch (RuntimeException e) {
            // JwtException (firma, caducidad, formato, claims) o IllegalArgumentException/NullPointerException
            // (sub o subject_type).
            throw new AuthenticationFailedException();
        }
    }

    private static Caller.Type type(String subjectType) {
        return switch (subjectType) {
            case "user" -> Caller.Type.USER;
            case "service" -> Caller.Type.SERVICE;
            default -> throw new AuthenticationFailedException();
        };
    }

    private static Set<String> permissions(String scope) {
        return scope == null ? Set.of() : Set.copyOf(Arrays.asList(scope.split(" ")));
    }
}
