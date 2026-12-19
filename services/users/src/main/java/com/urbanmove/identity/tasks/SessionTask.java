package com.urbanmove.identity.tasks;

import com.urbanmove.identity.tasks.ports.RefreshTokenRepository;
import com.urbanmove.identity.tasks.ports.AccessTokens;
import com.urbanmove.identity.tasks.ports.RefreshTokenSecrets;
import com.urbanmove.identity.tasks.ports.UserRepository;
import com.urbanmove.identity.model.AuthenticationFailedException;
import com.urbanmove.identity.model.RefreshToken;
import com.urbanmove.identity.model.RevocationReason;
import com.urbanmove.identity.model.Session;
import com.urbanmove.identity.model.UserCredential;
import com.urbanmove.identity.observability.IdentityMetrics;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Sesiones: access token JWT de vida corta + refresh token opaco de vida larga, guardado como hash.
 * Rotación: cada renovación invalida el refresh token usado y entrega uno nuevo. Si llega un token ya rotado,
 * alguien lo ha copiado (lo usó el cliente legítimo o el atacante): se revocan todas las sesiones del usuario.
 */
@Service
public class SessionTask {
    public static final String INVALID_SESSION = "Sesión inválida o caducada";

    private final RefreshTokenRepository refreshTokens;
    private final UserRepository users;
    private final AccessTokens accessTokens;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final IdentityMetrics metrics;
    private final Duration refreshTokenTtl;
    private final RefreshTokenSecrets secrets;

    public SessionTask(RefreshTokenRepository refreshTokens, UserRepository users, AccessTokens accessTokens,
                       RefreshTokenSecrets secrets, TransactionTemplate transactions, Clock clock, IdentityMetrics metrics,
                       @Value("${identity.tokens.refresh-ttl:P7D}") Duration refreshTokenTtl) {
        this.refreshTokens = refreshTokens;
        this.users = users;
        this.accessTokens = accessTokens;
        this.secrets = secrets;
        this.transactions = transactions;
        this.clock = clock;
        this.metrics = metrics;
        this.refreshTokenTtl = refreshTokenTtl;
    }

    /** Abre una sesión nueva para un usuario ya autenticado. */
    public Session start(UserCredential user) {
        String rawToken = secrets.generate();
        Instant now = clock.instant();
        refreshTokens.save(new RefreshToken(UUID.randomUUID(), user.getId(), secrets.hash(rawToken),
                now.plus(refreshTokenTtl), null, null));
        return new Session(accessTokens.generateToken(user), rawToken, accessTokens.accessTokenTtl().toSeconds());
    }

    /** @throws AuthenticationFailedException si el refresh token no existe, caducó o ya se usó (401) */
    public Session refresh(String rawToken) {
        // Dentro de una transacción para que la revocación por reutilización se confirme aunque luego se responda 401.
        Optional<Session> session = transactions.execute(status -> rotate(rawToken));
        if (session == null || session.isEmpty()) {
            throw new AuthenticationFailedException(INVALID_SESSION);
        }
        metrics.tokenRefresh("success");
        return session.get();
    }

    /** Cierra la sesión revocando su refresh token. Idempotente: un token desconocido no da error (no se revela nada). */
    public void logout(String rawToken) {
        refreshTokens.revokeActiveByHash(secrets.hash(rawToken), clock.instant(), RevocationReason.LOGOUT);
    }

    private Optional<Session> rotate(String rawToken) {
        Optional<RefreshToken> stored = refreshTokens.findByHashForUpdate(secrets.hash(rawToken));
        if (stored.isEmpty()) {
            metrics.tokenRefresh("failure");
            return Optional.empty();
        }
        RefreshToken token = stored.get();
        Instant now = clock.instant();
        if (token.revocationReason() == RevocationReason.ROTATED) {
            refreshTokens.revokeAllActiveForUser(token.userId(), now, RevocationReason.REUSE_DETECTED);
            metrics.tokenRefresh("reuse");
            return Optional.empty();
        }
        if (token.isRevoked() || token.isExpiredAt(now)) {
            metrics.tokenRefresh("failure");
            return Optional.empty();
        }
        refreshTokens.revoke(token.id(), now, RevocationReason.ROTATED);
        return users.findById(token.userId()).map(this::start);
    }
}
