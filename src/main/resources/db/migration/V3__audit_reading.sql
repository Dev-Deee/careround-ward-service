-- The administrators' list of charge changes and staffing overrides, newest first.
CREATE INDEX IF NOT EXISTS ix_audit_log_entries_timestamp ON audit_log_entries ("timestamp" DESC);
