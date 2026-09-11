-- User Database - identidad interna de UrbanGuard.
-- La entidad `Usuario` (User Service) NO es el censo residencial `Persona`
-- (Resident Service): aquí solo vive la cuenta (Auth0 user_id), su rol dentro
-- del conjunto y el conjunto al que pertenece.
--
-- user_id: identificador de negocio emitido por Auth0 (p. ej. "auth0|abc123"),
--          único. La columna `id` es una clave técnica (bigserial) solo para
--          persistencia local.
-- email:   único (distingue mayúsculas con citext) → garantiza idempotencia
--          del flujo de provisión (HU-039) y evita duplicados.
-- rol:     VARCHAR (no tipo nativo ENUM de Postgres) → agregar roles nuevos no
--          exige ALTER TYPE; el enum Java y @Enumerated(STRING) lo mapean.
-- conjunto_id: referencia lógica al conjunto residencial (Community Service).
--          SIN FK: database-per-service — User Service no habla con otras BDs.

CREATE TABLE users (
    id          BIGSERIAL    PRIMARY KEY,
    user_id     VARCHAR(255) NOT NULL UNIQUE,
    email       VARCHAR(255) NOT NULL UNIQUE,
    rol         VARCHAR(32)  NOT NULL,
    conjunto_id BIGINT       NOT NULL,
    activo      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMP    NOT NULL,
    updated_at  TIMESTAMP    NOT NULL
);

-- Consultas administrativas: "usuarios activos de un conjunto".
CREATE INDEX idx_users_conjunto_activo ON users (conjunto_id, activo);

-- Correo insensible a mayúsculas (conjunto_id A vs a).
CREATE INDEX idx_users_email_lower ON users (LOWER(email));