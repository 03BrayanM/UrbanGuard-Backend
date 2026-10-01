CREATE TABLE visitor_invitations (
    id UUID PRIMARY KEY,
    complex_id UUID NOT NULL,
    creator_user_id UUID NOT NULL,
    visitor_name VARCHAR(150) NOT NULL,
    guest_count INTEGER NOT NULL,
    visit_date DATE NOT NULL,
    token_hash CHAR(64) NOT NULL,
    encrypted_token BYTEA NOT NULL,
    encryption_iv BYTEA NOT NULL,
    encryption_key_version INTEGER NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    CONSTRAINT fk_visitor_invitations_complex
        FOREIGN KEY (complex_id) REFERENCES residential_complexes(id),
    CONSTRAINT ck_visitor_invitations_name
        CHECK (visitor_name ~ '[^[:space:]]'),
    CONSTRAINT ck_visitor_invitations_guest_count
        CHECK (guest_count > 0),
    CONSTRAINT ck_visitor_invitations_token_hash
        CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_visitor_invitations_iv_size
        CHECK (octet_length(encryption_iv) = 12),
    CONSTRAINT ck_visitor_invitations_key_version
        CHECK (encryption_key_version > 0),
    CONSTRAINT ck_visitor_invitations_status
        CHECK (status IN ('ACTIVE', 'USED')),
    CONSTRAINT ck_visitor_invitations_usage
        CHECK (
            (status = 'ACTIVE' AND used_at IS NULL)
            OR (status = 'USED' AND used_at IS NOT NULL)
        ),
    CONSTRAINT uq_visitor_invitations_token_hash UNIQUE (token_hash),
    CONSTRAINT uq_visitor_invitations_key_iv UNIQUE (encryption_key_version, encryption_iv)
);

CREATE INDEX ix_visitor_invitations_complex_creator_created
    ON visitor_invitations (complex_id, creator_user_id, created_at DESC);
