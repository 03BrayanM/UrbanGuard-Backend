CREATE TABLE checkpoints (
    id UUID PRIMARY KEY,
    complex_id UUID NOT NULL,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    location VARCHAR(200),
    active BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    created_by UUID NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_checkpoint_name CHECK (length(btrim(name)) > 0)
);

CREATE INDEX ix_checkpoints_complex_active_name ON checkpoints (complex_id, active, name, id);

CREATE TABLE checkpoint_tag_assignments (
    id UUID PRIMARY KEY,
    checkpoint_id UUID NOT NULL REFERENCES checkpoints(id),
    normalized_uid VARCHAR(64) NOT NULL,
    assigned_at TIMESTAMPTZ NOT NULL,
    assigned_by UUID NOT NULL,
    unassigned_at TIMESTAMPTZ,
    unassigned_by UUID,
    CONSTRAINT ck_tag_uid CHECK (normalized_uid ~ '^(?:[0-9A-F]{2}){2,32}$'),
    CONSTRAINT ck_tag_unassignment CHECK ((unassigned_at IS NULL) = (unassigned_by IS NULL)),
    CONSTRAINT ck_tag_time CHECK (unassigned_at IS NULL OR unassigned_at >= assigned_at)
);

CREATE INDEX ix_tag_history ON checkpoint_tag_assignments (checkpoint_id, assigned_at DESC, id);
CREATE UNIQUE INDEX ux_tag_active_uid ON checkpoint_tag_assignments (normalized_uid) WHERE unassigned_at IS NULL;
CREATE UNIQUE INDEX ux_tag_active_checkpoint ON checkpoint_tag_assignments (checkpoint_id) WHERE unassigned_at IS NULL;
