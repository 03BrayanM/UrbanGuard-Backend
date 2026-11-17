ALTER TABLE join_requests
    ADD COLUMN join_code_id UUID,
    ADD CONSTRAINT fk_join_requests_join_code
        FOREIGN KEY (join_code_id) REFERENCES join_codes(id);

CREATE INDEX ix_join_requests_join_code ON join_requests (join_code_id);
