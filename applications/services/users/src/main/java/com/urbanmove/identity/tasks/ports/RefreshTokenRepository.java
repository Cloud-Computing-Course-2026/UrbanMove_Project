package com.urbanmove.identity.tasks.ports;

import com.urbanmove.identity.model.RefreshToken;
import com.urbanmove.identity.model.RevocationReason;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository {
    void save(RefreshToken token);

    /** Busca y bloquea la fila hasta el fin de la transacción (dos renovaciones simultáneas no usan el mismo token). */
    Optional<RefreshToken> findByHashForUpdate(String tokenHash);

    void revoke(UUID id, Instant at, RevocationReason reason);

    /** Revoca un token activo por su hash. @return true si había un token activo */
    boolean revokeActiveByHash(String tokenHash, Instant at, RevocationReason reason);

    void revokeAllActiveForUser(UUID userId, Instant at, RevocationReason reason);
}
