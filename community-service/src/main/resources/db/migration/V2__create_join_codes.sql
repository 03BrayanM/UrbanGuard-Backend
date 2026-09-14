CREATE TABLE join_codes (
    id UUID PRIMARY KEY,
    complex_id UUID NOT NULL REFERENCES residential_complexes(id),
    code_hash CHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('ACTIVE', 'REVOKED')),
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    CONSTRAINT ck_join_codes_expiration CHECK (expires_at > created_at),
    CONSTRAINT ck_join_codes_revocation CHECK (
        (status = 'ACTIVE' AND revoked_at IS NULL)
        OR (status = 'REVOKED' AND revoked_at IS NOT NULL)
    ),
    CONSTRAINT uq_join_codes_code_hash UNIQUE (code_hash)
);

CREATE UNIQUE INDEX uq_join_codes_active_complex
    ON join_codes (complex_id) WHERE status = 'ACTIVE';
