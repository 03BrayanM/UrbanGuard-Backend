CREATE TABLE units (
    id UUID PRIMARY KEY,
    complex_id UUID NOT NULL REFERENCES residential_complexes(id),
    identifier VARCHAR(80) NOT NULL,
    normalized_identifier VARCHAR(80) NOT NULL,
    CONSTRAINT uq_units_complex_identifier UNIQUE (complex_id, normalized_identifier),
    CONSTRAINT uq_units_id_complex UNIQUE (id, complex_id)
);

ALTER TABLE memberships
    ADD COLUMN unit_id UUID REFERENCES units(id);

CREATE TABLE join_requests (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    complex_id UUID NOT NULL REFERENCES residential_complexes(id),
    unit_id UUID NOT NULL REFERENCES units(id),
    status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    created_at TIMESTAMPTZ NOT NULL,
    resolved_at TIMESTAMPTZ,
    resolved_by UUID,
    rejection_reason VARCHAR(500),
    role_sync_pending BOOLEAN NOT NULL DEFAULT FALSE,
    role_sync_error VARCHAR(500),
    CONSTRAINT fk_join_request_unit_complex
        FOREIGN KEY (unit_id, complex_id)
        REFERENCES units (id, complex_id)
);

CREATE UNIQUE INDEX uq_join_requests_pending_user_complex
    ON join_requests (user_id, complex_id)
    WHERE status = 'PENDING';

CREATE INDEX ix_join_requests_complex_status
    ON join_requests (complex_id, status);

CREATE INDEX ix_join_requests_user_status
    ON join_requests (user_id, status);
