BEGIN;

CREATE TABLE IF NOT EXISTS security_audit_logs (

    audit_id BIGINT GENERATED ALWAYS AS IDENTITY
        PRIMARY KEY,

    branch_id INTEGER,

    actor_user_id INTEGER,

    actor_username VARCHAR(100),

    action VARCHAR(80) NOT NULL,

    target_type VARCHAR(50),

    target_id VARCHAR(100),

    outcome VARCHAR(20) NOT NULL,

    details VARCHAR(500),

    created_at TIMESTAMPTZ NOT NULL
        DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_audit_outcome
        CHECK (
            outcome IN (
                'SUCCESS',
                'FAILURE',
                'DENIED'
            )
        ),

    CONSTRAINT chk_audit_action
        CHECK (BTRIM(action) <> '')
);

CREATE INDEX IF NOT EXISTS idx_audit_created_at
ON security_audit_logs (created_at DESC);

CREATE INDEX IF NOT EXISTS idx_audit_actor
ON security_audit_logs (actor_user_id);

CREATE INDEX IF NOT EXISTS idx_audit_action
ON security_audit_logs (action);

CREATE INDEX IF NOT EXISTS idx_audit_branch
ON security_audit_logs (branch_id, created_at DESC);

REVOKE ALL ON security_audit_logs FROM PUBLIC;

REVOKE ALL ON security_audit_logs FROM careplus_app;

GRANT SELECT, INSERT
ON security_audit_logs
TO careplus_app;

GRANT USAGE
ON SEQUENCE security_audit_logs_audit_id_seq
TO careplus_app;

COMMIT;
