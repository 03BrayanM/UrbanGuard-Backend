-- Token FCM del residente en el conjunto, el destinatario del aviso de cierre.
-- El par (fcm_token, conjunto_id) es único; el user_id es el public_id que
-- comparte community-service en memberships.

INSERT INTO device_tokens (id, user_id, conjunto_id, role, fcm_token, device_id)
VALUES ('55555555-5555-4555-8555-555555555555',
        '33333333-3333-4333-8333-333333333333',
        '11111111-1111-4111-8111-111111111111',
        'RESIDENT',
        'e2e-fcm-token-residente',
        'e2e-device');
