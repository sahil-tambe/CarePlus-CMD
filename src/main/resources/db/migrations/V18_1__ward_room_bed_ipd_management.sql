-- Phase 18: Advanced IPD, Ward, Room, Bed, Admission, Transfer & Discharge Management
-- Non-destructive, versioned migration for CarePlus HMS (PostgreSQL 16)

-- 1. Wards
CREATE TABLE IF NOT EXISTS wards (
    ward_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    ward_code VARCHAR(30) NOT NULL,
    ward_name VARCHAR(80) NOT NULL,
    department_id INTEGER REFERENCES departments(department_id) ON DELETE SET NULL,
    ward_category VARCHAR(50) NOT NULL,
    description VARCHAR(255),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (branch_id, ward_code),
    UNIQUE (branch_id, ward_name)
);

-- 2. Rooms
CREATE TABLE IF NOT EXISTS rooms (
    room_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    ward_id INTEGER NOT NULL REFERENCES wards(ward_id) ON DELETE RESTRICT,
    room_number VARCHAR(30) NOT NULL,
    room_category VARCHAR(50) NOT NULL,
    capacity INTEGER NOT NULL DEFAULT 1 CHECK (capacity > 0),
    standard_charge NUMERIC(12,2) NOT NULL DEFAULT 0.00 CHECK (standard_charge >= 0),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (ward_id, room_number)
);

-- 3. Seed wards and rooms from existing beds without altering bed_id
INSERT INTO wards (branch_id, ward_code, ward_name, ward_category, description)
SELECT DISTINCT
    COALESCE(b.branch_id, 1),
    'WARD-' || UPPER(REGEXP_REPLACE(b.ward_name, '[^A-Za-z0-9]+', '', 'g')),
    b.ward_name,
    UPPER(REGEXP_REPLACE(b.ward_name, '[^A-Za-z0-9]+', '_', 'g')),
    'Migrated existing ward'
FROM beds b
ON CONFLICT (branch_id, ward_name) DO NOTHING;

INSERT INTO rooms (branch_id, ward_id, room_number, room_category, capacity, standard_charge)
SELECT
    w.branch_id,
    w.ward_id,
    w.ward_code || '-R1',
    w.ward_category,
    GREATEST(COUNT(b.bed_id), 1),
    COALESCE(MAX(b.daily_rate), 0.00)
FROM wards w
LEFT JOIN beds b ON b.ward_name = w.ward_name AND COALESCE(b.branch_id, 1) = w.branch_id
GROUP BY w.branch_id, w.ward_id, w.ward_code, w.ward_category
ON CONFLICT (ward_id, room_number) DO NOTHING;

-- 4. Extend beds table
ALTER TABLE beds
    ADD COLUMN IF NOT EXISTS ward_id INTEGER REFERENCES wards(ward_id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS room_id INTEGER REFERENCES rooms(room_id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS bed_category VARCHAR(50),
    ADD COLUMN IF NOT EXISTS is_active BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS cleaning_required BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

UPDATE beds b
SET ward_id = w.ward_id,
    room_id = r.room_id,
    bed_category = COALESCE(b.bed_category, w.ward_category)
FROM wards w
JOIN rooms r ON r.ward_id = w.ward_id AND r.room_number = w.ward_code || '-R1'
WHERE b.ward_name = w.ward_name
  AND COALESCE(b.branch_id, 1) = w.branch_id
  AND b.ward_id IS NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_beds_status'
    ) THEN
        ALTER TABLE beds ADD CONSTRAINT chk_beds_status
            CHECK (status IN ('AVAILABLE', 'RESERVED', 'OCCUPIED', 'CLEANING', 'MAINTENANCE', 'OUT_OF_SERVICE'));
    END IF;
END $$;

-- 5. Bed reservations
CREATE TABLE IF NOT EXISTS bed_reservations (
    reservation_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    bed_id INTEGER NOT NULL REFERENCES beds(bed_id) ON DELETE RESTRICT,
    patient_id INTEGER NOT NULL REFERENCES patients(patient_id) ON DELETE CASCADE,
    reserved_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    reserved_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'FULFILLED', 'CANCELLED', 'EXPIRED')),
    notes VARCHAR(255)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_active_bed_reservation
    ON bed_reservations(bed_id)
    WHERE status = 'ACTIVE';

-- 6. Extend ipd_admissions
ALTER TABLE ipd_admissions
    ADD COLUMN IF NOT EXISTS admission_no VARCHAR(50),
    ADD COLUMN IF NOT EXISTS admission_type VARCHAR(30) NOT NULL DEFAULT 'PLANNED',
    ADD COLUMN IF NOT EXISTS treating_doctor_id INTEGER REFERENCES doctors(doctor_id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS department_id INTEGER REFERENCES departments(department_id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS admission_reason VARCHAR(255),
    ADD COLUMN IF NOT EXISTS referral_source VARCHAR(120),
    ADD COLUMN IF NOT EXISTS emergency_contact VARCHAR(120),
    ADD COLUMN IF NOT EXISTS estimated_stay_days INTEGER,
    ADD COLUMN IF NOT EXISTS rate_snapshot NUMERIC(12,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS emergency_exception_flag BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS created_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS discharge_requested_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS discharge_requested_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS discharge_authorized_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS discharge_authorized_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS discharged_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS final_invoice_id INTEGER REFERENCES invoices(invoice_id) ON DELETE RESTRICT,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

UPDATE ipd_admissions a
SET admission_no = COALESCE(a.admission_no, 'ADM-LEGACY-' || a.admission_id),
    treating_doctor_id = COALESCE(a.treating_doctor_id, a.doctor_id),
    rate_snapshot = CASE WHEN a.rate_snapshot = 0.00 THEN COALESCE(b.daily_rate, 0.00) ELSE a.rate_snapshot END
FROM beds b
WHERE a.bed_id = b.bed_id;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'uq_ipd_admissions_admission_no'
    ) THEN
        ALTER TABLE ipd_admissions ADD CONSTRAINT uq_ipd_admissions_admission_no UNIQUE (admission_no);
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_ipd_admissions_status'
    ) THEN
        ALTER TABLE ipd_admissions ADD CONSTRAINT chk_ipd_admissions_status
            CHECK (status IN ('ADMITTED', 'DISCHARGE_REQUESTED', 'DISCHARGE_AUTHORIZED', 'DISCHARGED', 'CANCELLED'));
    END IF;
END $$;

ALTER TABLE ipd_admissions ALTER COLUMN status TYPE VARCHAR(30);

DROP INDEX IF EXISTS uq_bed_active_adm;
DROP INDEX IF EXISTS uq_patient_active_adm;

CREATE UNIQUE INDEX IF NOT EXISTS uq_bed_active_adm
    ON ipd_admissions(bed_id)
    WHERE status IN ('ADMITTED', 'DISCHARGE_REQUESTED', 'DISCHARGE_AUTHORIZED');

CREATE UNIQUE INDEX IF NOT EXISTS uq_patient_active_adm
    ON ipd_admissions(patient_id)
    WHERE status IN ('ADMITTED', 'DISCHARGE_REQUESTED', 'DISCHARGE_AUTHORIZED');

-- 7. Bed occupancy history (preserves segment rates across transfers)
CREATE TABLE IF NOT EXISTS ipd_bed_occupancy_history (
    occupancy_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    admission_id INTEGER NOT NULL REFERENCES ipd_admissions(admission_id) ON DELETE CASCADE,
    ward_id INTEGER REFERENCES wards(ward_id) ON DELETE RESTRICT,
    room_id INTEGER REFERENCES rooms(room_id) ON DELETE RESTRICT,
    bed_id INTEGER NOT NULL REFERENCES beds(bed_id) ON DELETE RESTRICT,
    daily_rate_snapshot NUMERIC(12,2) NOT NULL CHECK (daily_rate_snapshot >= 0),
    started_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ended_at TIMESTAMPTZ,
    transfer_reason VARCHAR(255),
    moved_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT
);

INSERT INTO ipd_bed_occupancy_history (
    branch_id, admission_id, ward_id, room_id, bed_id, daily_rate_snapshot, started_at, ended_at, transfer_reason
)
SELECT
    COALESCE(a.branch_id, 1),
    a.admission_id,
    b.ward_id,
    b.room_id,
    a.bed_id,
    COALESCE(b.daily_rate, 0.00),
    a.admitted_at,
    a.discharged_at,
    'Initial migrated occupancy record'
FROM ipd_admissions a
JOIN beds b ON a.bed_id = b.bed_id
WHERE NOT EXISTS (
    SELECT 1 FROM ipd_bed_occupancy_history h WHERE h.admission_id = a.admission_id
);

-- 8. Inpatient service & daily charges
CREATE TABLE IF NOT EXISTS ipd_charges (
    charge_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    admission_id INTEGER NOT NULL REFERENCES ipd_admissions(admission_id) ON DELETE RESTRICT,
    charge_category VARCHAR(30) NOT NULL CHECK (charge_category IN (
        'ACCOMMODATION', 'NURSING', 'DOCTOR_VISIT', 'DIAGNOSTIC', 'LAB', 'PROCEDURE', 'CONSUMABLE', 'PHARMACY', 'OTHER'
    )),
    service_id INTEGER REFERENCES hospital_services(service_id) ON DELETE RESTRICT,
    medicine_id INTEGER REFERENCES medicines(medicine_id) ON DELETE RESTRICT,
    description VARCHAR(255) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    unit_price NUMERIC(12,2) NOT NULL CHECK (unit_price >= 0),
    line_total NUMERIC(12,2) NOT NULL CHECK (line_total >= 0),
    idempotency_key VARCHAR(100),
    charged_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    charged_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    invoice_id INTEGER REFERENCES invoices(invoice_id) ON DELETE RESTRICT,
    is_cancelled BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE (admission_id, idempotency_key)
);

-- 9. Inpatient advance payments & deposits
CREATE TABLE IF NOT EXISTS ipd_advances (
    advance_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    admission_id INTEGER NOT NULL REFERENCES ipd_admissions(admission_id) ON DELETE RESTRICT,
    patient_id INTEGER NOT NULL REFERENCES patients(patient_id) ON DELETE RESTRICT,
    receipt_no VARCHAR(60) NOT NULL UNIQUE,
    amount NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    payment_mode VARCHAR(20) NOT NULL,
    reference_no VARCHAR(80),
    collected_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    shift_id INTEGER REFERENCES cashier_shifts(shift_id) ON DELETE RESTRICT,
    allocated_invoice_id INTEGER REFERENCES invoices(invoice_id) ON DELETE RESTRICT,
    allocated_at TIMESTAMPTZ,
    status VARCHAR(20) NOT NULL DEFAULT 'COLLECTED'
        CHECK (status IN ('COLLECTED', 'ALLOCATED', 'REFUNDED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 10. Administrative discharge documents
CREATE TABLE IF NOT EXISTS ipd_discharge_documents (
    doc_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    admission_id INTEGER NOT NULL REFERENCES ipd_admissions(admission_id) ON DELETE RESTRICT,
    document_no VARCHAR(60) NOT NULL UNIQUE,
    generated_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    generated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    pdf_path VARCHAR(255) NOT NULL
);

-- 11. Least-privilege grants for careplus_app (no DELETE or TRUNCATE)
GRANT SELECT, INSERT, UPDATE ON
    wards, rooms, bed_reservations, ipd_bed_occupancy_history,
    ipd_charges, ipd_advances, ipd_discharge_documents
TO careplus_app;

GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO careplus_app;
