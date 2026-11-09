CREATE INDEX ix_visitor_invitations_complex_used_at_id
    ON visitor_invitations (complex_id, used_at DESC, id DESC)
    WHERE status = 'USED';
