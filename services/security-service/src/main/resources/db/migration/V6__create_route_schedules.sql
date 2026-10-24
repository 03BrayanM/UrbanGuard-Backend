-- V6: Add schedules to patrol routes and allow cascade delete on occurrences

CREATE TABLE patrol_route_schedules (
    id UUID PRIMARY KEY,
    route_id UUID NOT NULL,
    complex_id UUID NOT NULL,
    schedule_time TIME NOT NULL,
    days_of_week VARCHAR(32) NOT NULL,
    CONSTRAINT fk_route_schedule_route_complex FOREIGN KEY (route_id, complex_id)
        REFERENCES patrol_routes (id, complex_id) ON DELETE CASCADE
);

CREATE INDEX ix_route_schedules_route_complex ON patrol_route_schedules (route_id, complex_id);

-- Update occurrence_checkpoints FK to cascade
ALTER TABLE occurrence_checkpoints DROP CONSTRAINT fk_occurrence_checkpoint_occurrence;
ALTER TABLE occurrence_checkpoints ADD CONSTRAINT fk_occurrence_checkpoint_occurrence
    FOREIGN KEY (occurrence_id, complex_id) REFERENCES patrol_occurrences (id, complex_id) ON DELETE CASCADE;

-- Update patrol_executions FK to cascade
ALTER TABLE patrol_executions DROP CONSTRAINT fk_patrol_execution_occurrence_complex;
ALTER TABLE patrol_executions ADD CONSTRAINT fk_patrol_execution_occurrence_complex
    FOREIGN KEY (occurrence_id, complex_id) REFERENCES patrol_occurrences (id, complex_id) ON DELETE CASCADE;

-- Update fk_patrol_occurrence_route to ON DELETE CASCADE
ALTER TABLE patrol_occurrences DROP CONSTRAINT fk_patrol_occurrence_route;
ALTER TABLE patrol_occurrences ADD CONSTRAINT fk_patrol_occurrence_route
    FOREIGN KEY (route_id, complex_id) REFERENCES patrol_routes (id, complex_id) ON DELETE CASCADE;
