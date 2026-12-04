-- Phase 14 Non-Destructive Migration:
-- Departments, Extended Doctor Profiles, Weekly Schedules, Doctor Leaves, and Appointment Fee Snapshot

CREATE TABLE IF NOT EXISTS departments (
    department_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    code VARCHAR(20) NOT NULL,
    name VARCHAR(100) NOT NULL,
    description TEXT,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_departments_branch_code
    ON departments (branch_id, UPPER(code));

CREATE UNIQUE INDEX IF NOT EXISTS uq_departments_branch_name
    ON departments (branch_id, LOWER(name));

INSERT INTO departments (branch_id, code, name, description, is_active)
VALUES
    (1, 'GEN', 'General Medicine', 'Primary and internal outpatient medicine', TRUE),
    (1, 'PED', 'Pediatrics', 'Child and adolescent healthcare', TRUE)
ON CONFLICT DO NOTHING;

ALTER TABLE doctors
    ADD COLUMN IF NOT EXISTS department_id INTEGER NULL REFERENCES departments(department_id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS registration_no VARCHAR(60) NULL,
    ADD COLUMN IF NOT EXISTS registration_council VARCHAR(100) NULL,
    ADD COLUMN IF NOT EXISTS experience_years INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS contact_phone VARCHAR(20) NULL,
    ADD COLUMN IF NOT EXISTS email VARCHAR(120) NULL,
    ADD COLUMN IF NOT EXISTS employment_type VARCHAR(30) NOT NULL DEFAULT 'FULL_TIME',
    ADD COLUMN IF NOT EXISTS available_for_appointments BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'chk_doctors_experience_years'
          AND conrelid = 'doctors'::regclass
    ) THEN
        ALTER TABLE doctors
            ADD CONSTRAINT chk_doctors_experience_years
            CHECK (experience_years >= 0 AND experience_years <= 80);
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS uq_doctors_reg_no
    ON doctors (branch_id, UPPER(registration_council), UPPER(registration_no))
    WHERE registration_no IS NOT NULL AND registration_council IS NOT NULL;

UPDATE doctors
SET department_id = (SELECT department_id FROM departments WHERE branch_id = 1 AND UPPER(code) = 'GEN' LIMIT 1)
WHERE branch_id = 1 AND department_id IS NULL AND LOWER(specialization) LIKE '%general%';

UPDATE doctors
SET department_id = (SELECT department_id FROM departments WHERE branch_id = 1 AND UPPER(code) = 'PED' LIMIT 1)
WHERE branch_id = 1 AND department_id IS NULL AND (LOWER(specialization) LIKE '%paed%' OR LOWER(specialization) LIKE '%ped%');

CREATE TABLE IF NOT EXISTS doctor_schedules (
    schedule_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    doctor_id INTEGER NOT NULL REFERENCES doctors(doctor_id) ON DELETE CASCADE,
    day_of_week VARCHAR(15) NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    slot_duration_minutes INTEGER NOT NULL DEFAULT 15 CHECK (slot_duration_minutes BETWEEN 5 AND 120),
    max_appointments INTEGER NOT NULL DEFAULT 20 CHECK (max_appointments BETWEEN 1 AND 200),
    break_start TIME NULL,
    break_end TIME NULL,
    effective_from DATE NULL,
    effective_to DATE NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_schedule_times CHECK (end_time > start_time),
    CONSTRAINT chk_schedule_break CHECK (
        (break_start IS NULL AND break_end IS NULL)
        OR (break_start IS NOT NULL AND break_end IS NOT NULL AND break_end > break_start
            AND break_start >= start_time AND break_end <= end_time)
    )
);

CREATE INDEX IF NOT EXISTS idx_doctor_schedules_lookup
    ON doctor_schedules (branch_id, doctor_id, day_of_week, is_active);

CREATE TABLE IF NOT EXISTS doctor_leaves (
    leave_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    doctor_id INTEGER NOT NULL REFERENCES doctors(doctor_id) ON DELETE CASCADE,
    leave_start_date DATE NOT NULL,
    leave_end_date DATE NOT NULL,
    full_day BOOLEAN NOT NULL DEFAULT TRUE,
    start_time TIME NULL,
    end_time TIME NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_by INTEGER NULL REFERENCES users(user_id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_leave_dates CHECK (leave_end_date >= leave_start_date)
);

CREATE INDEX IF NOT EXISTS idx_doctor_leaves_lookup
    ON doctor_leaves (branch_id, doctor_id, status, leave_start_date, leave_end_date);

ALTER TABLE appointments
    ADD COLUMN IF NOT EXISTS consultation_fee NUMERIC(10,2) NULL;

GRANT SELECT, INSERT, UPDATE ON TABLE departments, doctor_schedules, doctor_leaves TO careplus_app;
GRANT USAGE, SELECT ON SEQUENCE departments_department_id_seq, doctor_schedules_schedule_id_seq, doctor_leaves_leave_id_seq TO careplus_app;
