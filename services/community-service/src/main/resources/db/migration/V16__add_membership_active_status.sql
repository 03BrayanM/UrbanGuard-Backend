ALTER TABLE memberships
    ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE;

CREATE INDEX ix_memberships_complex_role_active
    ON memberships (complex_id, role, active);
