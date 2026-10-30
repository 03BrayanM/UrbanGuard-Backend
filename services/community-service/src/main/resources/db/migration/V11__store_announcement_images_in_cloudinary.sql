ALTER TABLE announcement_attachments ALTER COLUMN content DROP NOT NULL;
ALTER TABLE announcement_attachments ADD COLUMN asset_id VARCHAR(255) UNIQUE;
ALTER TABLE announcement_attachments ADD COLUMN public_id VARCHAR(255) UNIQUE;
ALTER TABLE announcement_attachments ADD COLUMN resource_type VARCHAR(16);
ALTER TABLE announcement_attachments ADD COLUMN delivery_type VARCHAR(32);
ALTER TABLE announcement_attachments ADD COLUMN format VARCHAR(16);
ALTER TABLE announcement_attachments ADD COLUMN bytes BIGINT;
ALTER TABLE announcement_attachments ADD COLUMN width INTEGER;
ALTER TABLE announcement_attachments ADD COLUMN height INTEGER;

ALTER TABLE announcement_attachments ADD CONSTRAINT ck_announcement_attachment_storage CHECK (
    (content IS NOT NULL AND asset_id IS NULL AND public_id IS NULL AND resource_type IS NULL
        AND delivery_type IS NULL AND format IS NULL AND bytes IS NULL AND width IS NULL AND height IS NULL)
    OR
    (content IS NULL AND asset_id IS NOT NULL AND public_id IS NOT NULL AND resource_type IS NOT NULL
        AND delivery_type IS NOT NULL AND format IS NOT NULL AND bytes IS NOT NULL
        AND width IS NOT NULL AND height IS NOT NULL
        AND resource_type = 'image' AND delivery_type = 'authenticated'
        AND format IN ('jpg', 'jpeg', 'png', 'webp')
        AND bytes > 0 AND width > 0 AND height > 0
        AND width::BIGINT * height::BIGINT <= 64000000)
);
