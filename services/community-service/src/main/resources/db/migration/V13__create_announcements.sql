CREATE TABLE announcements (
    id UUID PRIMARY KEY,
    complex_id UUID NOT NULL,
    author_user_id UUID NOT NULL,
    title VARCHAR(100) NOT NULL,
    body VARCHAR(2000) NOT NULL,
    published_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_announcements_complex FOREIGN KEY (complex_id) REFERENCES residential_complexes (id)
);

CREATE INDEX idx_announcements_complex_published ON announcements (complex_id, published_at DESC);

CREATE TABLE announcement_attachments (
    announcement_id UUID PRIMARY KEY,
    file_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    size_bytes BIGINT NOT NULL,
    content BYTEA NOT NULL,
    CONSTRAINT fk_announcement_attachments_announcement FOREIGN KEY (announcement_id) REFERENCES announcements (id) ON DELETE CASCADE
);
