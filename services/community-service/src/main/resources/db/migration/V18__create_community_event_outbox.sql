CREATE TABLE community_event_outbox (
    event_id UUID PRIMARY KEY,
    routing_key VARCHAR(120) NOT NULL,
    payload_json TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ,
    claim_token UUID,
    claim_until TIMESTAMPTZ,
    attempts INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT ck_community_event_outbox_attempts CHECK (attempts >= 0)
);
CREATE INDEX ix_community_event_outbox_pending
    ON community_event_outbox (created_at, event_id) WHERE published_at IS NULL;
