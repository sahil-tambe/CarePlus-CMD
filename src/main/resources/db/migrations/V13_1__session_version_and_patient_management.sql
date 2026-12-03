-- Phase 12/13 Non-Destructive Migration:
-- 1. Dedicated users.session_version for session revocation (independent of last_login_at/updated_at)
-- 2. Extended patient demographics, emergency contact, status, audit tracking, constraints, and indexes

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS session_version INTEGER NOT NULL DEFAULT 1;

ALTER TABLE patients
    ADD COLUMN IF NOT EXISTS date_of_birth DATE NULL,
    ADD COLUMN IF NOT EXISTS alt_phone VARCHAR(20) NULL,
    ADD COLUMN IF NOT EXISTS email VARCHAR(120) NULL,
    ADD COLUMN IF NOT EXISTS city VARCHAR(80) NULL,
    ADD COLUMN IF NOT EXISTS state VARCHAR(80) NULL,
    ADD COLUMN IF NOT EXISTS pin_code VARCHAR(10) NULL,
    ADD COLUMN IF NOT EXISTS emergency_contact_name VARCHAR(100) NULL,
    ADD COLUMN IF NOT EXISTS emergency_contact_phone VARCHAR(20) NULL,
    ADD COLUMN IF NOT EXISTS emergency_contact_relation VARCHAR(50) NULL,
    ADD COLUMN IF NOT EXISTS registered_by INTEGER NULL REFERENCES users(user_id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS is_active BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN IF NOT EXISTS updated_by INTEGER NULL REFERENCES users(user_id) ON DELETE SET NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'chk_patients_pin_code'
          AND conrelid = 'patients'::regclass
    ) THEN
        ALTER TABLE patients
            ADD CONSTRAINT chk_patients_pin_code
            CHECK (pin_code IS NULL OR pin_code ~ '^[1-9][0-9]{5}$');
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'chk_patients_email'
          AND conrelid = 'patients'::regclass
    ) THEN
        ALTER TABLE patients
            ADD CONSTRAINT chk_patients_email
            CHECK (email IS NULL OR email ~ '^[^@\s]+@[^@\s]+\.[^@\s]+$');
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_patients_branch_phone
    ON patients (branch_id, phone);

CREATE INDEX IF NOT EXISTS idx_patients_branch_name_lower
    ON patients (branch_id, LOWER(full_name));

CREATE INDEX IF NOT EXISTS idx_patients_branch_abha
    ON patients (branch_id, abha_id)
    WHERE abha_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_patients_branch_active
    ON patients (branch_id, is_active);
