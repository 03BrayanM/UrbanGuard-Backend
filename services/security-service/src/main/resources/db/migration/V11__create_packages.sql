CREATE TABLE packages (
    id UUID PRIMARY KEY,
    complex_id UUID NOT NULL,
    residential_unit_id UUID,
    residential_unit_label VARCHAR(50),
    resident_id UUID,
    recipient_name VARCHAR(150) NOT NULL,
    sender VARCHAR(150),
    description VARCHAR(500) NOT NULL,
    observations VARCHAR(500),
    status VARCHAR(20) NOT NULL,
    received_by UUID NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    delivered_to VARCHAR(150),
    delivered_by UUID,
    delivered_at TIMESTAMPTZ,
    evidence_url VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT packages_status_check CHECK (status IN ('RECIBIDO', 'ENTREGADO', 'DEVUELTO', 'CANCELADO'))
);

CREATE INDEX ix_packages_complex_status ON packages(complex_id, status);
CREATE INDEX ix_packages_complex_received ON packages(complex_id, received_at DESC);
CREATE INDEX ix_packages_complex_resident ON packages(complex_id, resident_id);
