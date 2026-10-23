-- V4: Add finish / completion reasons and uniqueness to patrol occurrences
ALTER TABLE patrol_executions
    ADD COLUMN completion_reason VARCHAR(32);

-- Ensure occurrence uniqueness per complex, route, and schedule
ALTER TABLE patrol_occurrences
    ADD CONSTRAINT uq_patrol_occurrence_schedule UNIQUE (complex_id, route_id, scheduled_at);
