-- Canal `packages`: aviso al residente cuando la porteria registra un paquete
-- a su nombre. El CHECK replica la lista blanca de EventContract.CHANNELS y los
-- IDs de canal de Android (NotificationChannels), que deben coincidir exacto o
-- Android 8+ silencia el push.
ALTER TABLE inbox_notifications DROP CONSTRAINT chk_inbox_notifications_channel;
ALTER TABLE inbox_notifications ADD CONSTRAINT chk_inbox_notifications_channel
    CHECK (channel IN ('visitors', 'requests', 'announcements', 'patrol', 'pqrs', 'packages'));
