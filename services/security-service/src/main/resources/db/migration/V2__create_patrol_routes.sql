ALTER TABLE checkpoints ADD CONSTRAINT uq_checkpoint_id_complex UNIQUE (id, complex_id);

CREATE TABLE patrol_routes (
    id UUID PRIMARY KEY,
    complex_id UUID NOT NULL,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL,
    created_by UUID NOT NULL,
    CONSTRAINT uq_patrol_route_id_complex UNIQUE (id, complex_id),
    CONSTRAINT ck_patrol_route_name CHECK (length(btrim(regexp_replace(name, '[[:space:]]+', ' ', 'g'))) > 0)
);

CREATE UNIQUE INDEX ux_patrol_route_complex_normalized_name
    ON patrol_routes (complex_id, lower(btrim(regexp_replace(name, '[[:space:]]+', ' ', 'g'))));
CREATE INDEX ix_patrol_routes_complex_created_id ON patrol_routes (complex_id, created_at DESC, id DESC);

CREATE TABLE route_checkpoints (
    route_id UUID NOT NULL,
    checkpoint_id UUID NOT NULL,
    complex_id UUID NOT NULL,
    position INTEGER NOT NULL,
    CONSTRAINT pk_route_checkpoints PRIMARY KEY (route_id, position),
    CONSTRAINT uq_route_checkpoint UNIQUE (route_id, checkpoint_id),
    CONSTRAINT ck_route_checkpoint_position CHECK (position >= 1),
    CONSTRAINT fk_route_checkpoint_route_complex FOREIGN KEY (route_id, complex_id)
        REFERENCES patrol_routes (id, complex_id),
    CONSTRAINT fk_route_checkpoint_checkpoint_complex FOREIGN KEY (checkpoint_id, complex_id)
        REFERENCES checkpoints (id, complex_id)
);

CREATE INDEX ix_route_checkpoints_checkpoint_complex ON route_checkpoints (checkpoint_id, complex_id);
