package com.urbanmove.geolocation.infrastructure.web;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Verifica en local los tokens de personas que emite Identidad (HS256 con el JWT_SECRET compartido), como Reservas.
 * Solo acepta subject_type=user. El token de servicio de Flota lo valida FleetAccess por separado.
 */
@Component
class PersonTokenVerifier {
    /** Nombre de este servicio en el claim aud. */
    private static final String AUDIENCE = "geolocation";

    private final SecretKey key;
    private final String issuer;

    /** FleetAccess ya impide arrancar sin estas dos variables. */
    PersonTokenVerifier(@Value("${JWT_ISSUER:}") String issuer, @Value("${JWT_SECRET:}") String secret) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.issuer = issuer;
    }

    Person verify(String token) {
        try {
            Claims claims = Jwts.parser()
                    .sig().clear().add(Jwts.SIG.HS256).and() // solo HS256: no se acepta el algoritmo que diga el token
                    .verifyWith(key)
                    .requireIssuer(issuer)
                    .requireAudience(AUDIENCE)
                    .require("subject_type", "user")
                    .build().parseSignedClaims(token).getPayload();
            if (claims.getExpiration() == null) {
                throw new AuthenticationFailedException();
            }
            return new Person(UUID.fromString(claims.getSubject()), permissions(claims.get("scope", String.class)));
        } catch (RuntimeException e) {
            // JwtException (firma, caducidad, formato, claims) o IllegalArgumentException/NullPointerException (sub).
            throw new AuthenticationFailedException();
        }
    }

    private static Set<String> permissions(String scope) {
        return scope == null ? Set.of() : Set.copyOf(Arrays.asList(scope.split(" ")));
    }
}
