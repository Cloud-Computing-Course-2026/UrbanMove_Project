package com.urbanmove.identity.model;

import java.time.Instant;
import java.util.UUID;

/** Refresh token guardado: solo su hash. revokedAt/revocationReason son null mientras sigue activo. */
public record RefreshToken(UUID id, UUID userId, String tokenHash, Instant expiresAt,
                           Instant revokedAt, RevocationReason revocationReason) {

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean isExpiredAt(Instant now) {
        return !expiresAt.isAfter(now);
    }
}
