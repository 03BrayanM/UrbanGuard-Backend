-- User Database - identidad interna de UrbanGuard (usuario puro).
-- La entidad `Usuario` (Identity Service) NO es el censo residencial `Persona`
-- (Resident Service): aquí solo vive la cuenta (Auth0 user_id), el email y los
-- datos personales. NO se persiste rol ni conjunto_id: esos conceptos viven en
-- Auth0 (emisión de claims del JWT) y en los servicios de dominio.
--
-- user_id: identificador de negocio emitido por Auth0 (p. ej. "auth0|abc123"),
--          único. La columna `id` es una clave técnica (bigserial) solo para
--          persistencia local.
-- email:   único → garantiza idempotencia del flujo de provisión (HU-039) y
--          evita duplicados (la unicidad se resuelve sin distinguir mayúsculas
--          vía el índice LOWER(email)).
-- nombres/apellidos/telefono: datos personales de la cuenta; son opcionales en
--          la base (la obligatoriedad la exige el DTO en el límite HTTP).

CREATE TABLE users (
    id          BIGSERIAL    PRIMARY KEY,
    user_id     VARCHAR(255) NOT NULL UNIQUE,
    email       VARCHAR(255) NOT NULL UNIQUE,
    nombres     VARCHAR(100),
    apellidos   VARCHAR(100),
    telefono    VARCHAR(30),
    activo      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMP    NOT NULL,
    updated_at  TIMESTAMP    NOT NULL
);

-- Correo insensible a mayúsculas (A vs a).
CREATE INDEX idx_users_email_lower ON users (LOWER(email));