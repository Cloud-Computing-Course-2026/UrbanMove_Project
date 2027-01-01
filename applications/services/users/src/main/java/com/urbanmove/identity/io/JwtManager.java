package com.urbanmove.identity.io;

import com.urbanmove.identity.model.AuthenticatedUser;
import com.urbanmove.identity.model.Role;
import com.urbanmove.identity.model.Scope;
import com.urbanmove.identity.model.ServiceClient;
import com.urbanmove.identity.model.TokenAudience;
import com.urbanmove.identity.model.UserCredential;
import com.urbanmove.identity.tasks.ports.AccessTokens;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/** Adaptador del puerto AccessTokens: firma y verifica JWT HS256 con jjwt. Claims en docs/contrato-token.md. */
@Component
public class JwtManager implements AccessTokens {
    /** HS256 exige una clave de al menos 256 bits (32 bytes). */
    static final int MIN_SECRET_BYTES = 32;

    private final SecretKey key;
    private final String issuer;
    private final Duration accessTokenTtl;
    private final Clock clock;

    /**
     * El secreto y el emisor llegan de JWT_SECRET y JWT_ISSUER (ver application.properties).
     * Si falta alguno, el servicio no arranca: es preferible fallar al inicio que firmar tokens con una clave débil
     * o sin decir de qué entorno son.
     */
    public JwtManager(@Value("${urbanmove.jwt.secret:}") String secret,
                      @Value("${urbanmove.jwt.issuer:}") String issuer,
                      @Value("${identity.tokens.access-ttl:PT15M}") Duration accessTokenTtl,
                      Clock clock) {
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "JWT_SECRET no definido o demasiado corto: se necesitan al menos " + MIN_SECRET_BYTES + " bytes");
        }
        if (issuer.isBlank()) {
            throw new IllegalStateException("JWT_ISSUER no definido: indica el entorno, p. ej. urbanmove-local");
        }
        this.key = Keys.hmacShaKeyFor(secretBytes);
        this.issuer = issuer;
        this.accessTokenTtl = accessTokenTtl;
        this.clock = clock;
    }

    /** Vida del access token: corta, porque no se puede revocar (el logout solo invalida el refresh token). */
    @Override
    public Duration accessTokenTtl() {
        return accessTokenTtl;
    }

    @Override
    public String generateToken(UserCredential user) {
        // sub = userId (UUID): identificador estable
        return token(user.getId().toString(), "user", TokenAudience.FOR_PEOPLE, user.getRole().scopes())
                .claim("email", user.getEmail())
                .claim("role", user.getRole().name())
                .compact();
    }

    @Override
    public String generateServiceToken(ServiceClient client) {
        return token(client.clientId(), "service", client.account().audience(), client.account().scopes()).compact();
    }

    /** Lo común a los dos tipos de token: emisor, audiencia, sujeto, permisos, caducidad y firma. */
    private JwtBuilder token(String subject, String subjectType, List<String> audience, List<Scope> scopes) {
        Instant now = clock.instant();
        return Jwts.builder()
                .issuer(issuer)
                .audience().add(audience).and()
                .subject(subject)
                .claim("subject_type", subjectType)
                .claim("scope", Scope.format(scopes))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(accessTokenTtl)))
                .signWith(key, Jwts.SIG.HS256); // sin indicarlo, jjwt usa HS512 si la clave tiene 64 bytes o más
    }

    /**
     * Comprueba firma, expiración, emisor, audiencia y que sea de una persona; si no, lanza una excepción
     * (también si el sub no es un UUID, p. ej. tokens antiguos que llevaban el email en sub).
     */
    @Override
    public AuthenticatedUser validate(String token) {
        Claims claims = Jwts.parser()
                .sig().clear().add(Jwts.SIG.HS256).and() // solo HS256: no se acepta el algoritmo que diga el token
                .verifyWith(key)
                .requireIssuer(issuer)
                .requireAudience(TokenAudience.USERS)
                .require("subject_type", "user")
                .build()
                .parseSignedClaims(token)
                .getPayload();
        return new AuthenticatedUser(
                UUID.fromString(claims.getSubject()),
                claims.get("email", String.class),
                Role.valueOf(claims.get("role", String.class)));
    }
}
