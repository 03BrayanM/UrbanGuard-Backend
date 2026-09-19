-- Auth0 Organizations: vínculo conjunto <-> organización de Auth0 e idempotencia
-- natural de la creación de conjuntos.

ALTER TABLE residential_complexes
    ADD COLUMN auth0_organization_id VARCHAR(255);

-- Una "dirección" física no aloja dos conjuntos idénticos: esta unicidad evita
-- que un doble clic o reintento HTTP duplique el conjunto (y, por transitividad,
-- la organización y la membresía ADMIN).
ALTER TABLE residential_complexes
    ADD CONSTRAINT uq_residential_complexes_natural_key UNIQUE (name, address, city);