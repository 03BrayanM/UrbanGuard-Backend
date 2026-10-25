ALTER TABLE patrol_reports
    ADD COLUMN category VARCHAR(24) NOT NULL DEFAULT 'OTHER';

ALTER TABLE patrol_reports
    ADD CONSTRAINT ck_patrol_report_category
        CHECK (category IN ('SECURITY', 'INFRASTRUCTURE', 'LIGHTING', 'CLEANING', 'OTHER'));
