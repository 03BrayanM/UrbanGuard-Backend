CREATE TABLE inbox_notifications (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL,
    complex_id UUID NOT NULL,
    user_id UUID,
    role VARCHAR(32),
    title VARCHAR(255) NOT NULL,
    body TEXT NOT NULL,
    channel VARCHAR(32) NOT NULL,
    priority VARCHAR(16) NOT NULL,
    data_json TEXT,
    deep_link VARCHAR(512),
    read_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE UNIQUE INDEX uq_inbox_notifications_event_user ON inbox_notifications (event_id, user_id)
    WHERE user_id IS NOT NULL;
CREATE UNIQUE INDEX uq_inbox_notifications_event_role ON inbox_notifications (event_id, role, complex_id)
    WHERE user_id IS NULL AND role IS NOT NULL;
CREATE UNIQUE INDEX uq_inbox_notifications_event_conjunto ON inbox_notifications (event_id, complex_id)
    WHERE user_id IS NULL AND role IS NULL;
CREATE INDEX ix_inbox_notifications_user_read ON inbox_notifications (complex_id, user_id, read_at, created_at DESC)
    WHERE user_id IS NOT NULL;
CREATE INDEX ix_inbox_notifications_role_read ON inbox_notifications (complex_id, role, read_at, created_at DESC)
    WHERE user_id IS NULL AND role IS NOT NULL AND user_id IS NULL;
CREATE INDEX ix_inbox_notifications_conjunto_read ON inbox_notifications (complex_id, read_at, created_at DESC)
    WHERE user_id IS NULL AND role IS NULL;
CREATE INDEX ix_inbox_notifications_event ON inbox_notifications (event_id);
ALTER TABLE inbox_notifications ADD CONSTRAINT chk_inbox_notifications_channel CHECK (channel IN ('visitors','requests','announcements','patrol'));
ALTER TABLE inbox_notifications ADD CONSTRAINT chk_inbox_notifications_priority CHECK (priority IN ('HIGH','NORMAL'));
ALTER TABLE inbox_notifications ADD CONSTRAINT chk_inbox_notifications_audience CHECK (
    (user_id IS NOT NULL AND role IS NULL) OR (user_id IS NULL AND role IS NOT NULL) OR (user_id IS NULL AND role IS NULL)
);
ALTER TABLE inbox_notifications ADD CONSTRAINT chk_inbox_notifications_role CHECK (role IS NULL OR role IN ('RESIDENT','GUARD','ADMIN'));
