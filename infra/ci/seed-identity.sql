INSERT INTO users (
    user_id,
    email,
    nombres,
    apellidos,
    telefono,
    activo,
    created_at,
    updated_at,
    public_id
) VALUES
    ('auth0|zap-admin', 'zap-admin@example.test', 'ZAP', 'Admin', NULL, TRUE, now(), now(),
     'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'),
    ('auth0|zap-guard', 'zap-guard@example.test', 'ZAP', 'Guard', NULL, TRUE, now(), now(),
     'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb'),
    ('auth0|zap-resident', 'zap-resident@example.test', 'ZAP', 'Resident', NULL, TRUE, now(), now(),
     'cccccccc-cccc-4ccc-8ccc-cccccccccccc')
ON CONFLICT DO NOTHING;
