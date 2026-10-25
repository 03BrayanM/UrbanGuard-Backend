INSERT INTO residential_complexes (
    id,
    name,
    address,
    city,
    number_of_units,
    auth0_organization_id
) VALUES (
    '11111111-1111-4111-8111-111111111111',
    'Conjunto ZAP CI',
    'Calle 1 # 1-1',
    'Popayan',
    10,
    'org_ci_fake'
)
ON CONFLICT DO NOTHING;

INSERT INTO units (
    id,
    complex_id,
    identifier,
    normalized_identifier
) VALUES
    ('22222222-2222-4222-8222-222222222221',
     '11111111-1111-4111-8111-111111111111', 'A-101', 'a-101'),
    ('22222222-2222-4222-8222-222222222222',
     '11111111-1111-4111-8111-111111111111', 'A-102', 'a-102')
ON CONFLICT DO NOTHING;

INSERT INTO memberships (
    id,
    user_id,
    complex_id,
    role,
    unit,
    unit_id
) VALUES
    ('44444444-4444-4444-8444-444444444441',
     'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',
     '11111111-1111-4111-8111-111111111111', 'ADMIN', NULL, NULL),
    ('44444444-4444-4444-8444-444444444442',
     'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb',
     '11111111-1111-4111-8111-111111111111', 'GUARD', NULL, NULL),
    ('44444444-4444-4444-8444-444444444443',
     'cccccccc-cccc-4ccc-8ccc-cccccccccccc',
     '11111111-1111-4111-8111-111111111111', 'RESIDENT', 'A-101',
     '22222222-2222-4222-8222-222222222221')
ON CONFLICT DO NOTHING;
