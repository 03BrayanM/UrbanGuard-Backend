ALTER TABLE patrol_routes
    ADD COLUMN archived BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX ix_patrol_routes_complex_active
    ON patrol_routes (complex_id, active)
    WHERE archived = FALSE;
