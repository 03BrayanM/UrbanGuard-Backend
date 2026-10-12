-- Tokens de dispositivo, idempotencia de eventos y registro de entregas.
-- El user_id es el public_id UUID de identity-service (el mismo que usa
-- community-service en memberships.user_id), nunca el sub de Auth0.

CREATE TABLE device_tokens (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    conjunto_id UUID NOT NULL,
    role VARCHAR(32) NOT NULL
        CONSTRAINT chk_device_tokens_role CHECK (role IN ('RESIDENT', 'GUARD', 'ADMIN')),
    fcm_token VARCHAR(512) NOT NULL,
    device_id VARCHAR(128),
    platform VARCHAR(16) NOT NULL DEFAULT 'ANDROID',
    active BOOLEAN NOT NULL DEFAULT TRUE,
    last_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_device_tokens_fcm_conjunto UNIQUE (fcm_token, conjunto_id),
    CONSTRAINT chk_device_tokens_fcm_not_blank CHECK (btrim(fcm_token) <> '')
);

-- Un dispositivo puede registrarse en varios conjuntos; el teléfono
-- compartido se resuelve reasignando el user_id dentro del par
-- (fcm_token, conjunto_id).
CREATE INDEX ix_device_tokens_user_active
    ON device_tokens (user_id) WHERE active;
CREATE INDEX ix_device_tokens_conjunto_role_active
    ON device_tokens (conjunto_id, role) WHERE active;
CREATE INDEX ix_device_tokens_conjunto_active
    ON device_tokens (conjunto_id) WHERE active;

CREATE TABLE processed_events (
    event_id UUID PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE notification_deliveries (
    id UUID PRIMARY KEY,
    -- Diferible: processed_events y deliveries se insertan en la misma
    -- transacción después del envío, en cualquier orden; se valida al commit.
    event_id UUID NOT NULL REFERENCES processed_events (event_id)
        DEFERRABLE INITIALLY DEFERRED,
    token_id UUID NOT NULL REFERENCES device_tokens (id),
    status VARCHAR(16) NOT NULL
        CONSTRAINT chk_deliveries_status CHECK (status IN ('SENT', 'FAILED', 'TOKEN_INVALID')),
    fcm_message_id VARCHAR(256),
    error_code VARCHAR(64),
    sent_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_deliveries_event ON notification_deliveries (event_id);
