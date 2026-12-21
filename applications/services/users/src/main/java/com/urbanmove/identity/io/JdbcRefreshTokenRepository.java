package com.urbanmove.identity.io;

import com.urbanmove.identity.tasks.ports.RefreshTokenRepository;
import com.urbanmove.identity.model.RefreshToken;
import com.urbanmove.identity.model.RevocationReason;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Refresh tokens en la tabla refresh_tokens (V3). Mismo estilo que JdbcUserRepository: SQL explícito. */
@Repository
public class JdbcRefreshTokenRepository implements RefreshTokenRepository {

    private static final RowMapper<RefreshToken> TOKEN_MAPPER = (rs, rowNum) -> new RefreshToken(
            rs.getObject("id", UUID.class),
            rs.getObject("user_id", UUID.class),
            rs.getString("token_hash"),
            rs.getTimestamp("expires_at").toInstant(),
            toInstant(rs.getTimestamp("revoked_at")),
            rs.getString("revocation_reason") == null ? null : RevocationReason.valueOf(rs.getString("revocation_reason")));

    private final JdbcTemplate jdbc;

    public JdbcRefreshTokenRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(RefreshToken token) {
        jdbc.update("INSERT INTO refresh_tokens (id, user_id, token_hash, expires_at) VALUES (?, ?, ?, ?)",
                token.id(), token.userId(), token.tokenHash(), Timestamp.from(token.expiresAt()));
    }

    @Override
    public Optional<RefreshToken> findByHashForUpdate(String tokenHash) {
        return jdbc.query("""
                SELECT id, user_id, token_hash, expires_at, revoked_at, revocation_reason
                FROM refresh_tokens WHERE token_hash = ? FOR UPDATE
                """, TOKEN_MAPPER, tokenHash).stream().findFirst();
    }

    @Override
    public void revoke(UUID id, Instant at, RevocationReason reason) {
        jdbc.update("UPDATE refresh_tokens SET revoked_at = ?, revocation_reason = ? WHERE id = ?",
                Timestamp.from(at), reason.name(), id);
    }

    @Override
    public boolean revokeActiveByHash(String tokenHash, Instant at, RevocationReason reason) {
        return jdbc.update("""
                UPDATE refresh_tokens SET revoked_at = ?, revocation_reason = ?
                WHERE token_hash = ? AND revoked_at IS NULL
                """, Timestamp.from(at), reason.name(), tokenHash) > 0;
    }

    @Override
    public void revokeAllActiveForUser(UUID userId, Instant at, RevocationReason reason) {
        jdbc.update("""
                UPDATE refresh_tokens SET revoked_at = ?, revocation_reason = ?
                WHERE user_id = ? AND revoked_at IS NULL
                """, Timestamp.from(at), reason.name(), userId);
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
