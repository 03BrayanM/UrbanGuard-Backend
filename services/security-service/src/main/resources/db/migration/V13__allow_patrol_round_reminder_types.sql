ALTER TABLE patrol_compliance_notifications
    DROP CONSTRAINT IF EXISTS ck_patrol_compliance_notification_type;

ALTER TABLE patrol_compliance_notifications
    ADD CONSTRAINT ck_patrol_compliance_notification_type
        CHECK (type IN ('POINTS_MISSING', 'TIMEOUT', 'NOT_PERFORMED', 'ROUND_DUE', 'ROUND_EXPIRING'));
