-- Datos mínimos para ejercitar el cierre de PQRS: un conjunto, un administrador,
-- un residente y tres PQRS radicadas.
--
--   PQRS 1 → se resuelve (debe notificar)
--   PQRS 2 → se rechaza (debe notificar)
--   PQRS 3 → pasa a IN_PROGRESS (no debe notificar)
--
-- Los UUID son fijos para que las aserciones del runner sean legibles.

INSERT INTO residential_complexes (id, name, address, city, number_of_units)
VALUES ('11111111-1111-4111-8111-111111111111', 'Conjunto E2E', 'Calle 1 # 2-3', 'Popayan', 24);

INSERT INTO memberships (id, user_id, complex_id, role, unit)
VALUES
    ('66666666-6666-4666-8666-666666666666', '22222222-2222-4222-8222-222222222222',
     '11111111-1111-4111-8111-111111111111', 'ADMIN', NULL),
    ('77777777-7777-4777-8777-777777777777', '33333333-3333-4333-8333-333333333333',
     '11111111-1111-4111-8111-111111111111', 'RESIDENT', 'Apto 301');

INSERT INTO pqrs (id, complex_id, author_id, type, subject, description, status, created_at, updated_at)
VALUES
    ('44444444-4444-4444-8444-444444444444', '11111111-1111-4111-8111-111111111111',
     '33333333-3333-4333-8333-333333333333', 'CLAIM',
     'Fuga de agua en el pasillo', 'Sale agua desde ayer en el pasillo del tercer piso',
     'SUBMITTED', now() - interval '2 days', now() - interval '2 days'),
    ('44444444-4444-4444-8444-444444444445', '11111111-1111-4111-8111-111111111111',
     '33333333-3333-4333-8333-333333333333', 'COMPLAINT',
     'Ruido en horas de la noche', 'Musica alta despues de las 11 pm',
     'SUBMITTED', now() - interval '1 day', now() - interval '1 day'),
    ('44444444-4444-4444-8444-444444444446', '11111111-1111-4111-8111-111111111111',
     '33333333-3333-4333-8333-333333333333', 'PETITION',
     'Solicitud de luminaria', 'Falta luz en el parqueadero de visitantes',
     'SUBMITTED', now() - interval '3 hours', now() - interval '3 hours');
