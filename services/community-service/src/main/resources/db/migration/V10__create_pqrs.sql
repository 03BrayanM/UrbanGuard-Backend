CREATE TABLE pqrs (
    id UUID PRIMARY KEY,
    complex_id UUID NOT NULL REFERENCES residential_complexes(id),
    author_id UUID NOT NULL,
    type VARCHAR(16) NOT NULL,
    subject VARCHAR(120) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_pqrs_type CHECK (type IN ('PETITION', 'COMPLAINT', 'CLAIM', 'SUGGESTION')),
    CONSTRAINT ck_pqrs_status CHECK (status = 'SUBMITTED'),
    CONSTRAINT ck_pqrs_subject CHECK (subject ~ '[^[:space:]]'),
    CONSTRAINT ck_pqrs_description CHECK (description ~ '[^[:space:]]')
);

CREATE TABLE pqrs_idempotency (
    id UUID PRIMARY KEY,
    complex_id UUID NOT NULL REFERENCES residential_complexes(id),
    author_id UUID NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    fingerprint VARCHAR(64) NOT NULL,
    pqrs_id UUID NOT NULL REFERENCES pqrs(id),
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_pqrs_idempotency_scope UNIQUE (complex_id, author_id, idempotency_key),
    CONSTRAINT uq_pqrs_idempotency_pqrs UNIQUE (pqrs_id),
    CONSTRAINT ck_pqrs_idempotency_key CHECK (idempotency_key ~ '^[!-~]{1,128}$'),
    CONSTRAINT ck_pqrs_idempotency_fingerprint CHECK (fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_pqrs_idempotency_expiry CHECK (expires_at > created_at)
);

CREATE INDEX ix_pqrs_idempotency_expiry ON pqrs_idempotency (expires_at);
