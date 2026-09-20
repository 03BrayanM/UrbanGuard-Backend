ALTER TABLE join_requests
    ADD COLUMN organization_sync_pending BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN organization_sync_error VARCHAR(500);
