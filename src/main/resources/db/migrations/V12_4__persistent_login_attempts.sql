-- Versioned non-destructive migration for persistent failed login protection (Phase 12.4)
CREATE TABLE IF NOT EXISTS login_attempts (
    username_key VARCHAR(100) PRIMARY KEY,
    failed_attempts INTEGER NOT NULL DEFAULT 0 CHECK (failed_attempts >= 0),
    last_failure_at TIMESTAMPTZ NULL,
    locked_until TIMESTAMPTZ NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_login_attempts_cleanup
    ON login_attempts (locked_until, last_failure_at);

GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE login_attempts TO careplus_app;
