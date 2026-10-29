CREATE TABLE patrol_event_outbox (
    event_id UUID PRIMARY KEY,
    routing_key VARCHAR(120) NOT NULL,
    payload_json TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,
    claim_token UUID,
    claim_until TIMESTAMPTZ,
    attempts INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT ck_patrol_event_outbox_attempts CHECK (attempts >= 0)
);
CREATE INDEX ix_patrol_event_outbox_pending
    ON patrol_event_outbox (created_at, event_id) WHERE published_at IS NULL;

CREATE TABLE patrol_compliance_notifications (
    id UUID PRIMARY KEY,
    complex_id UUID NOT NULL,
    occurrence_id UUID NOT NULL,
    execution_id UUID,
    type VARCHAR(32) NOT NULL,
    notified_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_patrol_compliance_notification UNIQUE (complex_id, occurrence_id, type),
    CONSTRAINT ck_patrol_compliance_notification_type CHECK (type IN ('POINTS_MISSING', 'TIMEOUT', 'NOT_PERFORMED'))
);
