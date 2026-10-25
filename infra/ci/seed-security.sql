INSERT INTO checkpoints (
    id,
    complex_id,
    name,
    description,
    location,
    active,
    created_at,
    created_by,
    updated_at
) VALUES (
    '55555555-5555-4555-8555-555555555555',
    '11111111-1111-4111-8111-111111111111',
    'Punto ZAP CI',
    'Checkpoint sembrado para pruebas DAST',
    'Entrada principal',
    TRUE,
    now(),
    'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',
    now()
)
ON CONFLICT DO NOTHING;

INSERT INTO checkpoint_tag_assignments (
    id,
    checkpoint_id,
    normalized_uid,
    assigned_at,
    assigned_by
) VALUES (
    '77777777-7777-4777-8777-777777777777',
    '55555555-5555-4555-8555-555555555555',
    'AABBCCDD',
    now(),
    'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
)
ON CONFLICT DO NOTHING;

INSERT INTO patrol_routes (
    id,
    complex_id,
    name,
    description,
    active,
    created_at,
    created_by
) VALUES (
    '66666666-6666-4666-8666-666666666666',
    '11111111-1111-4111-8111-111111111111',
    'Ruta ZAP CI',
    'Ruta sembrada para pruebas DAST',
    TRUE,
    now(),
    'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa'
)
ON CONFLICT DO NOTHING;

INSERT INTO route_checkpoints (
    route_id,
    checkpoint_id,
    complex_id,
    position
) VALUES (
    '66666666-6666-4666-8666-666666666666',
    '55555555-5555-4555-8555-555555555555',
    '11111111-1111-4111-8111-111111111111',
    1
)
ON CONFLICT DO NOTHING;
