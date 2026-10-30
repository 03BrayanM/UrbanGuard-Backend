-- UG-xx: respuesta administrativa y trazabilidad de estados de PQRS.
-- Todas las columnas nuevas son opcionales para no alterar el INSERT de la
-- creación de PQRS, que sigue naciendo en SUBMITTED sin respuesta.

ALTER TABLE pqrs
    ADD COLUMN admin_response VARCHAR(2000),
    ADD COLUMN responded_by UUID,
    ADD COLUMN responded_at TIMESTAMPTZ,
    ADD COLUMN updated_at TIMESTAMPTZ,
    ADD COLUMN resolved_at TIMESTAMPTZ;

-- Las filas existentes nunca se han actualizado por un administrador: su
-- última modificación conocida es la creación.
UPDATE pqrs SET updated_at = created_at WHERE updated_at IS NULL;

ALTER TABLE pqrs
    ADD CONSTRAINT ck_pqrs_admin_response
        CHECK (admin_response IS NULL OR admin_response ~ '[^[:space:]]'),
    ADD CONSTRAINT ck_pqrs_responded_at
        CHECK (responded_at IS NULL OR responded_by IS NOT NULL),
    ADD CONSTRAINT ck_pqrs_resolved_at
        CHECK (resolved_at IS NULL OR status = 'RESOLVED');

ALTER TABLE pqrs DROP CONSTRAINT ck_pqrs_status;
ALTER TABLE pqrs ADD CONSTRAINT ck_pqrs_status
    CHECK (status IN ('SUBMITTED', 'IN_REVIEW', 'IN_PROGRESS', 'RESOLVED', 'REJECTED', 'CLOSED'));

CREATE INDEX ix_pqrs_complex_updated ON pqrs (complex_id, updated_at DESC, id DESC);

CREATE TABLE pqrs_status_history (
    id UUID PRIMARY KEY,
    pqrs_id UUID NOT NULL REFERENCES pqrs(id) ON DELETE CASCADE,
    from_status VARCHAR(16) NOT NULL,
    to_status VARCHAR(16) NOT NULL,
    response VARCHAR(2000) NOT NULL,
    responded_by UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_pqrs_history_from CHECK (from_status IN
        ('SUBMITTED', 'IN_REVIEW', 'IN_PROGRESS', 'RESOLVED', 'REJECTED', 'CLOSED')),
    CONSTRAINT ck_pqrs_history_to CHECK (to_status IN
        ('SUBMITTED', 'IN_REVIEW', 'IN_PROGRESS', 'RESOLVED', 'REJECTED', 'CLOSED')),
    CONSTRAINT ck_pqrs_history_response CHECK (response ~ '[^[:space:]]')
);

CREATE INDEX ix_pqrs_status_history_pqrs_created
    ON pqrs_status_history (pqrs_id, created_at, id);
