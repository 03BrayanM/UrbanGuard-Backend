-- Identidad de dominio independiente del subject de Auth0. V1 permanece intacta.
ALTER TABLE users ADD COLUMN public_id UUID;

-- PostgreSQL 17 proporciona gen_random_uuid() sin extensiones adicionales.
-- El backfill se ejecuta una sola vez para las filas existentes.
UPDATE users SET public_id = gen_random_uuid() WHERE public_id IS NULL;

ALTER TABLE users ALTER COLUMN public_id SET NOT NULL;
ALTER TABLE users ADD CONSTRAINT uk_users_public_id UNIQUE (public_id);

-- Un access token válido no garantiza el claim email durante JIT.
ALTER TABLE users ALTER COLUMN email DROP NOT NULL;
