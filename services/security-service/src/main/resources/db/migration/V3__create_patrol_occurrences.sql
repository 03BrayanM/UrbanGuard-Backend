CREATE TABLE patrol_calendar_locks (
    complex_id UUID PRIMARY KEY
);

CREATE TABLE patrol_occurrences (
    id UUID PRIMARY KEY,
    complex_id UUID NOT NULL,
    route_id UUID NOT NULL,
    route_name_snapshot VARCHAR(120) NOT NULL,
    scheduled_at TIMESTAMPTZ NOT NULL,
    earliest_start_at TIMESTAMPTZ NOT NULL,
    deadline_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    created_by UUID NOT NULL,
    CONSTRAINT uq_patrol_occurrence_id_complex UNIQUE (id, complex_id),
    CONSTRAINT fk_patrol_occurrence_route FOREIGN KEY (route_id, complex_id)
        REFERENCES patrol_routes (id, complex_id),
    CONSTRAINT ck_patrol_occurrence_window CHECK
        (earliest_start_at < scheduled_at AND scheduled_at < deadline_at)
);
CREATE INDEX ix_patrol_occurrence_complex_schedule ON patrol_occurrences (complex_id, scheduled_at, id);

CREATE TABLE occurrence_checkpoints (
    occurrence_id UUID NOT NULL,
    complex_id UUID NOT NULL,
    checkpoint_id UUID NOT NULL,
    position INTEGER NOT NULL,
    name_snapshot VARCHAR(120) NOT NULL,
    CONSTRAINT pk_occurrence_checkpoints PRIMARY KEY (occurrence_id, position),
    CONSTRAINT uq_occurrence_checkpoint UNIQUE (occurrence_id, checkpoint_id),
    CONSTRAINT uq_occurrence_checkpoint_identity UNIQUE (occurrence_id, position, checkpoint_id),
    CONSTRAINT fk_occurrence_checkpoint_occurrence FOREIGN KEY (occurrence_id, complex_id)
        REFERENCES patrol_occurrences (id, complex_id),
    CONSTRAINT fk_occurrence_checkpoint_checkpoint FOREIGN KEY (checkpoint_id, complex_id)
        REFERENCES checkpoints (id, complex_id),
    CONSTRAINT ck_occurrence_checkpoint_position CHECK (position > 0)
);

CREATE TABLE patrol_executions (
    id UUID PRIMARY KEY,
    occurrence_id UUID NOT NULL UNIQUE REFERENCES patrol_occurrences (id),
    complex_id UUID NOT NULL,
    guard_id UUID NOT NULL,
    started_at TIMESTAMPTZ NOT NULL,
    completed_at TIMESTAMPTZ,
    CONSTRAINT uq_patrol_execution_occurrence_identity UNIQUE (id, occurrence_id),
    CONSTRAINT fk_patrol_execution_occurrence_complex FOREIGN KEY (occurrence_id, complex_id)
        REFERENCES patrol_occurrences (id, complex_id),
    CONSTRAINT ck_patrol_execution_time CHECK (completed_at IS NULL OR completed_at >= started_at)
);
CREATE INDEX ix_patrol_execution_guard ON patrol_executions (guard_id, started_at DESC);

CREATE TABLE guard_active_claims (
    guard_id UUID PRIMARY KEY,
    execution_id UUID NOT NULL UNIQUE REFERENCES patrol_executions (id)
);

CREATE TABLE checkpoint_scans (
    id UUID PRIMARY KEY,
    execution_id UUID NOT NULL,
    occurrence_id UUID NOT NULL,
    checkpoint_id UUID NOT NULL,
    position INTEGER NOT NULL,
    scanned_at TIMESTAMPTZ NOT NULL,
    tag_assignment_id UUID NOT NULL REFERENCES checkpoint_tag_assignments (id),
    CONSTRAINT uq_checkpoint_scan_execution_position UNIQUE (execution_id, position),
    CONSTRAINT uq_checkpoint_scan_execution_checkpoint UNIQUE (execution_id, checkpoint_id),
    CONSTRAINT fk_checkpoint_scan_execution FOREIGN KEY (execution_id, occurrence_id)
        REFERENCES patrol_executions (id, occurrence_id),
    CONSTRAINT fk_checkpoint_scan_expected FOREIGN KEY (occurrence_id, position, checkpoint_id)
        REFERENCES occurrence_checkpoints (occurrence_id, position, checkpoint_id)
);

CREATE TABLE scan_idempotency_records (
    execution_id UUID NOT NULL REFERENCES patrol_executions (id),
    idempotency_key VARCHAR(120) NOT NULL,
    request_uid VARCHAR(64) NOT NULL,
    response_status INTEGER NOT NULL,
    response_json TEXT NOT NULL,
    scan_id UUID REFERENCES checkpoint_scans (id),
    CONSTRAINT pk_scan_idempotency PRIMARY KEY (execution_id, idempotency_key),
    CONSTRAINT ck_scan_idempotency_key CHECK (length(btrim(idempotency_key)) > 0)
);
