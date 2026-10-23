CREATE TABLE patrol_reports (
    id UUID PRIMARY KEY,
    complex_id UUID NOT NULL,
    guard_id UUID NOT NULL,
    description VARCHAR(1000) NOT NULL,
    reported_at TIMESTAMPTZ NOT NULL,
    execution_id UUID,
    occurrence_id UUID,
    checkpoint_id UUID,
    asset_id VARCHAR(255) NOT NULL UNIQUE,
    public_id VARCHAR(255) NOT NULL UNIQUE,
    resource_type VARCHAR(16) NOT NULL,
    delivery_type VARCHAR(32) NOT NULL,
    format VARCHAR(16) NOT NULL,
    bytes BIGINT NOT NULL,
    width INTEGER NOT NULL,
    height INTEGER NOT NULL,
    CONSTRAINT ck_patrol_report_description CHECK (length(btrim(description)) > 0),
    CONSTRAINT ck_patrol_report_relation CHECK (
        (execution_id IS NULL AND occurrence_id IS NULL AND checkpoint_id IS NULL)
        OR (execution_id IS NOT NULL AND occurrence_id IS NOT NULL)),
    CONSTRAINT ck_patrol_report_asset CHECK (
        resource_type = 'image' AND delivery_type = 'authenticated'
        AND format IN ('jpg', 'jpeg', 'png', 'webp')
        AND bytes > 0 AND width > 0 AND height > 0
        AND width::BIGINT * height::BIGINT <= 64000000),
    CONSTRAINT fk_patrol_report_occurrence FOREIGN KEY (occurrence_id, complex_id)
        REFERENCES patrol_occurrences (id, complex_id),
    CONSTRAINT fk_patrol_report_execution FOREIGN KEY (execution_id, occurrence_id)
        REFERENCES patrol_executions (id, occurrence_id),
    CONSTRAINT fk_patrol_report_checkpoint FOREIGN KEY (occurrence_id, checkpoint_id)
        REFERENCES occurrence_checkpoints (occurrence_id, checkpoint_id)
);
CREATE INDEX ix_patrol_reports_complex_time ON patrol_reports (complex_id, reported_at DESC, id DESC);
CREATE INDEX ix_patrol_reports_guard_time ON patrol_reports (complex_id, guard_id, reported_at DESC, id DESC);

CREATE TABLE patrol_report_requests (
    id UUID PRIMARY KEY,
    complex_id UUID NOT NULL,
    guard_id UUID NOT NULL,
    idempotency_key VARCHAR(120) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    report_id UUID NOT NULL UNIQUE,
    public_id VARCHAR(255) NOT NULL UNIQUE,
    reported_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(24) NOT NULL,
    lease_token UUID,
    lease_until TIMESTAMPTZ,
    asset_id VARCHAR(255),
    response_json TEXT,
    updated_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_patrol_report_request_key UNIQUE (complex_id, guard_id, idempotency_key),
    CONSTRAINT ck_patrol_report_request_key CHECK (length(btrim(idempotency_key)) > 0),
    CONSTRAINT ck_patrol_report_request_status CHECK
        (status IN ('RESERVED', 'UPLOADED', 'COMPLETED', 'CLEANUP_PENDING')),
    CONSTRAINT ck_patrol_report_request_hash CHECK (request_hash ~ '^[0-9a-f]{64}$')
);
CREATE INDEX ix_patrol_report_requests_recovery ON patrol_report_requests (status, lease_until, updated_at);
CREATE INDEX ix_patrol_report_requests_expiry ON patrol_report_requests (expires_at);

CREATE TABLE patrol_report_outbox (
    event_id UUID PRIMARY KEY,
    report_id UUID NOT NULL UNIQUE REFERENCES patrol_reports (id),
    routing_key VARCHAR(120) NOT NULL,
    payload_json TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,
    claim_token UUID,
    claim_until TIMESTAMPTZ,
    attempts INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT ck_patrol_report_outbox_attempts CHECK (attempts >= 0)
);
CREATE INDEX ix_patrol_report_outbox_pending
    ON patrol_report_outbox (created_at, event_id) WHERE published_at IS NULL;
