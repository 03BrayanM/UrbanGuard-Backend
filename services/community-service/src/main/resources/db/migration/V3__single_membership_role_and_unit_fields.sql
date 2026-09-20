ALTER TABLE memberships
    ADD COLUMN role VARCHAR(32),
    ADD COLUMN unit TEXT;

DO $$
BEGIN
    IF EXISTS (
        SELECT m.id
        FROM memberships m
        LEFT JOIN membership_roles mr ON mr.membership_id = m.id
        GROUP BY m.id
        HAVING COUNT(mr.role) <> 1
    ) THEN
        RAISE EXCEPTION 'V3 requires exactly one existing role for every membership';
    END IF;
END
$$;

UPDATE memberships m
SET role = mr.role
FROM membership_roles mr
WHERE mr.membership_id = m.id;

ALTER TABLE memberships
    ADD CONSTRAINT ck_memberships_role CHECK (role IN ('ADMIN', 'RESIDENT', 'GUARD')),
    ALTER COLUMN role SET NOT NULL;

DROP TABLE membership_roles;

ALTER TABLE residential_complexes
    ADD COLUMN number_of_units INTEGER;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM residential_complexes WHERE number_of_units IS NULL) THEN
        RAISE EXCEPTION 'V3 cannot infer number_of_units for an existing residential complex';
    END IF;
END
$$;

ALTER TABLE residential_complexes
    ADD CONSTRAINT ck_residential_complexes_number_of_units CHECK (number_of_units > 0),
    ALTER COLUMN number_of_units SET NOT NULL;
