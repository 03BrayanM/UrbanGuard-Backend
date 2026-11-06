ALTER TABLE users ADD COLUMN profile_photo_asset_id VARCHAR(255);
ALTER TABLE users ADD COLUMN profile_photo_public_id VARCHAR(512);
ALTER TABLE users ADD COLUMN profile_photo_format VARCHAR(16);
ALTER TABLE users ADD COLUMN profile_photo_revision BIGINT NOT NULL DEFAULT 0;

ALTER TABLE users ADD CONSTRAINT ck_users_profile_photo_complete CHECK (
    (profile_photo_asset_id IS NULL AND profile_photo_public_id IS NULL AND profile_photo_format IS NULL)
    OR (profile_photo_asset_id IS NOT NULL AND profile_photo_public_id IS NOT NULL AND profile_photo_format IS NOT NULL)
);
