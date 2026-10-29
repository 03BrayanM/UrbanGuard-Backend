CREATE TABLE patrol_guards_snapshot (
    guard_id UUID PRIMARY KEY,
    complex_id UUID,
    first_name VARCHAR(100),
    last_name VARCHAR(100),
    full_name VARCHAR(200) NOT NULL,
    document_number VARCHAR(50),
    email VARCHAR(150),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    synced_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_patrol_guards_snapshot_complex ON patrol_guards_snapshot (complex_id);
