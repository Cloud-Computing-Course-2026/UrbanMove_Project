-- Sesiones: un refresh token por inicio de sesión. Solo se guarda su hash SHA-256, nunca el token.
CREATE TABLE refresh_tokens (
    id                UUID PRIMARY KEY,
    user_id           UUID        NOT NULL REFERENCES users_auth (id),
    token_hash        CHAR(64)    NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at        TIMESTAMP WITH TIME ZONE,
    revocation_reason VARCHAR(20),
    CONSTRAINT refresh_tokens_hash_uk UNIQUE (token_hash),
    CONSTRAINT refresh_tokens_reason_ck
        CHECK (revocation_reason IN ('ROTATED', 'LOGOUT', 'REUSE_DETECTED'))
);

CREATE INDEX refresh_tokens_user_idx ON refresh_tokens (user_id);
