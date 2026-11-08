CREATE TABLE owner_tenants (
    id UUID PRIMARY KEY,
    complex_id UUID NOT NULL REFERENCES residential_complexes(id),
    unit_id UUID NOT NULL REFERENCES units(id),
    resident_type VARCHAR(16) NOT NULL CHECK (resident_type IN ('OWNER', 'TENANT')),
    nombres VARCHAR(100) NOT NULL,
    apellidos VARCHAR(100) NOT NULL,
    documento VARCHAR(30) NOT NULL,
    email VARCHAR(254) NOT NULL,
    telefono VARCHAR(30) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT fk_owner_tenants_unit_complex
        FOREIGN KEY (unit_id, complex_id)
        REFERENCES units (id, complex_id)
);

CREATE UNIQUE INDEX uq_owner_tenants_active_owner_per_unit
    ON owner_tenants (unit_id)
    WHERE resident_type = 'OWNER' AND active;

CREATE UNIQUE INDEX uq_owner_tenants_active_document_type_per_unit
    ON owner_tenants (unit_id, documento, resident_type)
    WHERE active;

CREATE INDEX ix_owner_tenants_complex_active
    ON owner_tenants (complex_id, active);
