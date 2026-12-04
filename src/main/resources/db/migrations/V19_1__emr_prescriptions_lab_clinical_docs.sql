-- Phase 19: EMR, Clinical Encounters, Prescriptions, Laboratory & Clinical Documents
-- Non-destructive, versioned migration for CarePlus HMS (PostgreSQL 16)

-- 1. Clinical encounters
CREATE TABLE IF NOT EXISTS clinical_encounters (
    encounter_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    encounter_no VARCHAR(50) NOT NULL UNIQUE,
    patient_id INTEGER NOT NULL REFERENCES patients(patient_id) ON DELETE RESTRICT,
    doctor_id INTEGER NOT NULL REFERENCES doctors(doctor_id) ON DELETE RESTRICT,
    appointment_id INTEGER REFERENCES appointments(appointment_id) ON DELETE RESTRICT,
    admission_id INTEGER REFERENCES ipd_admissions(admission_id) ON DELETE RESTRICT,
    encounter_type VARCHAR(30) NOT NULL CHECK (encounter_type IN (
        'OPD_CONSULTATION', 'IPD_CONSULTATION', 'FOLLOW_UP', 'EMERGENCY', 'SPECIALIST_REFERRAL'
    )),
    started_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMPTZ,
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN'
        CHECK (status IN ('OPEN', 'IN_PROGRESS', 'SIGNED', 'AMENDED', 'CLOSED')),
    responsible_user_id INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_open_appt_encounter
    ON clinical_encounters(appointment_id)
    WHERE appointment_id IS NOT NULL AND status IN ('OPEN', 'IN_PROGRESS');

CREATE UNIQUE INDEX IF NOT EXISTS uq_open_ipd_encounter
    ON clinical_encounters(admission_id)
    WHERE admission_id IS NOT NULL AND encounter_type = 'IPD_CONSULTATION' AND status IN ('OPEN', 'IN_PROGRESS');

-- 2. Electronic medical records (versioned clinical notes)
CREATE TABLE IF NOT EXISTS clinical_notes (
    note_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    encounter_id INTEGER NOT NULL REFERENCES clinical_encounters(encounter_id) ON DELETE RESTRICT,
    patient_id INTEGER NOT NULL REFERENCES patients(patient_id) ON DELETE RESTRICT,
    version_no INTEGER NOT NULL DEFAULT 1,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'SIGNED', 'AMENDED')),
    chief_complaint TEXT,
    history_of_present_illness TEXT,
    past_medical_history TEXT,
    surgical_history TEXT,
    family_history TEXT,
    social_history TEXT,
    examination_findings TEXT,
    assessment TEXT,
    recorded_diagnosis TEXT,
    treatment_plan TEXT,
    follow_up_instructions TEXT,
    notes_text TEXT,
    amendment_reason VARCHAR(255),
    parent_note_id INTEGER REFERENCES clinical_notes(note_id) ON DELETE RESTRICT,
    authored_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    signed_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    signed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 3. Patient allergies & medical alerts
CREATE TABLE IF NOT EXISTS patient_allergies (
    allergy_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    patient_id INTEGER NOT NULL REFERENCES patients(patient_id) ON DELETE RESTRICT,
    record_status VARCHAR(30) NOT NULL DEFAULT 'KNOWN_ALLERGY'
        CHECK (record_status IN ('KNOWN_ALLERGY', 'NO_KNOWN_ALLERGIES')),
    allergen VARCHAR(150),
    reaction_description VARCHAR(255),
    severity VARCHAR(30),
    verification_status VARCHAR(30) NOT NULL DEFAULT 'CLINICIAN_RECORDED',
    recorded_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    correction_notes VARCHAR(255),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 4. Vital signs & clinical observations
CREATE TABLE IF NOT EXISTS vital_signs (
    vital_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    patient_id INTEGER NOT NULL REFERENCES patients(patient_id) ON DELETE RESTRICT,
    encounter_id INTEGER REFERENCES clinical_encounters(encounter_id) ON DELETE RESTRICT,
    admission_id INTEGER REFERENCES ipd_admissions(admission_id) ON DELETE RESTRICT,
    observation_type VARCHAR(40) NOT NULL,
    measurement_value VARCHAR(40) NOT NULL,
    unit VARCHAR(30) NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    recorded_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    is_amended BOOLEAN NOT NULL DEFAULT FALSE,
    amendment_reason VARCHAR(255)
);

-- 5. Prescriptions & items
CREATE TABLE IF NOT EXISTS prescriptions (
    prescription_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    prescription_no VARCHAR(50) NOT NULL UNIQUE,
    patient_id INTEGER NOT NULL REFERENCES patients(patient_id) ON DELETE RESTRICT,
    prescribing_doctor_id INTEGER NOT NULL REFERENCES doctors(doctor_id) ON DELETE RESTRICT,
    prescribed_by_user_id INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    encounter_id INTEGER REFERENCES clinical_encounters(encounter_id) ON DELETE RESTRICT,
    appointment_id INTEGER REFERENCES appointments(appointment_id) ON DELETE RESTRICT,
    admission_id INTEGER REFERENCES ipd_admissions(admission_id) ON DELETE RESTRICT,
    status VARCHAR(30) NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT', 'FINALIZED', 'PARTIALLY_DISPENSED', 'DISPENSED', 'CANCELLED', 'AMENDED')),
    version_no INTEGER NOT NULL DEFAULT 1,
    clinician_instructions TEXT,
    follow_up_instructions TEXT,
    cancellation_reason VARCHAR(255),
    finalized_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS prescription_items (
    rx_item_id SERIAL PRIMARY KEY,
    prescription_id INTEGER NOT NULL REFERENCES prescriptions(prescription_id) ON DELETE CASCADE,
    medicine_id INTEGER REFERENCES medicines(medicine_id) ON DELETE RESTRICT,
    medicine_name_snapshot VARCHAR(160) NOT NULL,
    strength VARCHAR(60),
    dosage_instructions VARCHAR(160) NOT NULL,
    route VARCHAR(60),
    frequency VARCHAR(80),
    duration_text VARCHAR(80),
    prescribed_qty INTEGER NOT NULL CHECK (prescribed_qty > 0),
    dispensed_qty INTEGER NOT NULL DEFAULT 0 CHECK (dispensed_qty >= 0 AND dispensed_qty <= prescribed_qty),
    special_instructions VARCHAR(255),
    authorized_substitution_note VARCHAR(255)
);

CREATE TABLE IF NOT EXISTS prescription_dispense_logs (
    dispense_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    prescription_id INTEGER REFERENCES prescriptions(prescription_id) ON DELETE RESTRICT,
    rx_item_id INTEGER REFERENCES prescription_items(rx_item_id) ON DELETE RESTRICT,
    invoice_id INTEGER NOT NULL REFERENCES invoices(invoice_id) ON DELETE RESTRICT,
    medicine_id INTEGER NOT NULL REFERENCES medicines(medicine_id) ON DELETE RESTRICT,
    quantity_dispensed INTEGER NOT NULL CHECK (quantity_dispensed > 0),
    dispensed_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    dispensed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_external_rx BOOLEAN NOT NULL DEFAULT FALSE,
    external_rx_reference VARCHAR(120),
    external_rx_notes VARCHAR(255)
);

-- 6. Laboratory test catalog
CREATE TABLE IF NOT EXISTS lab_tests (
    test_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    test_code VARCHAR(40) NOT NULL,
    test_name VARCHAR(150) NOT NULL,
    test_category VARCHAR(60) NOT NULL,
    description VARCHAR(255),
    specimen_type VARCHAR(60),
    price NUMERIC(12,2) NOT NULL DEFAULT 0.00 CHECK (price >= 0),
    department_id INTEGER REFERENCES departments(department_id) ON DELETE SET NULL,
    turnaround_hours INTEGER NOT NULL DEFAULT 24 CHECK (turnaround_hours > 0),
    service_id INTEGER REFERENCES hospital_services(service_id) ON DELETE SET NULL,
    reference_range_note VARCHAR(255),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (branch_id, test_code)
);

INSERT INTO lab_tests (branch_id, test_code, test_name, test_category, specimen_type, price, turnaround_hours) VALUES
    (1, 'LAB-CBC', 'Complete Blood Count (CBC)', 'HEMATOLOGY', 'EDTA Whole Blood', 350.00, 6),
    (1, 'LAB-FBS', 'Fasting Blood Glucose', 'BIOCHEMISTRY', 'Fluoride Plasma', 180.00, 4),
    (1, 'LAB-LIPID', 'Lipid Profile', 'BIOCHEMISTRY', 'Serum', 650.00, 12),
    (1, 'LAB-LFT', 'Liver Function Test (LFT)', 'BIOCHEMISTRY', 'Serum', 700.00, 12),
    (1, 'LAB-URINE', 'Urine Routine Examination', 'URINE_EXAMINATION', 'Random Urine', 200.00, 4)
ON CONFLICT (branch_id, test_code) DO NOTHING;

-- 7. Laboratory orders, specimens & results
CREATE TABLE IF NOT EXISTS lab_orders (
    order_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    order_no VARCHAR(50) NOT NULL UNIQUE,
    patient_id INTEGER NOT NULL REFERENCES patients(patient_id) ON DELETE RESTRICT,
    ordering_doctor_id INTEGER NOT NULL REFERENCES doctors(doctor_id) ON DELETE RESTRICT,
    ordered_by_user_id INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    encounter_id INTEGER REFERENCES clinical_encounters(encounter_id) ON DELETE RESTRICT,
    admission_id INTEGER REFERENCES ipd_admissions(admission_id) ON DELETE RESTRICT,
    priority VARCHAR(20) NOT NULL DEFAULT 'ROUTINE' CHECK (priority IN ('ROUTINE', 'URGENT', 'STAT')),
    clinical_instructions VARCHAR(255),
    status VARCHAR(30) NOT NULL DEFAULT 'ORDERED' CHECK (status IN (
        'ORDERED', 'SAMPLE_PENDING', 'SAMPLE_COLLECTED', 'IN_PROCESS', 'RESULT_ENTERED', 'VERIFIED', 'RELEASED', 'CANCELLED'
    )),
    invoice_id INTEGER REFERENCES invoices(invoice_id) ON DELETE RESTRICT,
    ordered_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS lab_order_items (
    order_item_id SERIAL PRIMARY KEY,
    order_id INTEGER NOT NULL REFERENCES lab_orders(order_id) ON DELETE CASCADE,
    test_id INTEGER NOT NULL REFERENCES lab_tests(test_id) ON DELETE RESTRICT,
    test_name_snapshot VARCHAR(150) NOT NULL,
    price_snapshot NUMERIC(12,2) NOT NULL CHECK (price_snapshot >= 0),
    status VARCHAR(30) NOT NULL DEFAULT 'ORDERED'
);

CREATE TABLE IF NOT EXISTS lab_specimens (
    specimen_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    specimen_no VARCHAR(50) NOT NULL UNIQUE,
    order_id INTEGER NOT NULL REFERENCES lab_orders(order_id) ON DELETE RESTRICT,
    patient_id INTEGER NOT NULL REFERENCES patients(patient_id) ON DELETE RESTRICT,
    specimen_type VARCHAR(60) NOT NULL,
    collected_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    collected_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    received_at TIMESTAMPTZ,
    received_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    status VARCHAR(20) NOT NULL DEFAULT 'COLLECTED' CHECK (status IN ('COLLECTED', 'RECEIVED', 'REJECTED')),
    rejection_reason VARCHAR(255),
    recollection_of_specimen_id INTEGER REFERENCES lab_specimens(specimen_id) ON DELETE RESTRICT
);

CREATE TABLE IF NOT EXISTS lab_config (
    branch_id INTEGER PRIMARY KEY REFERENCES branches(branch_id) ON DELETE CASCADE,
    require_independent_verifier BOOLEAN NOT NULL DEFAULT TRUE
);

INSERT INTO lab_config (branch_id, require_independent_verifier) VALUES (1, TRUE) ON CONFLICT (branch_id) DO NOTHING;

CREATE TABLE IF NOT EXISTS lab_results (
    result_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    order_id INTEGER NOT NULL REFERENCES lab_orders(order_id) ON DELETE RESTRICT,
    order_item_id INTEGER NOT NULL REFERENCES lab_order_items(order_item_id) ON DELETE RESTRICT,
    test_id INTEGER NOT NULL REFERENCES lab_tests(test_id) ON DELETE RESTRICT,
    result_value VARCHAR(255) NOT NULL,
    result_type VARCHAR(20) NOT NULL CHECK (result_type IN ('NUMERIC', 'QUALITATIVE', 'TEXT')),
    unit VARCHAR(40),
    applicable_reference_range VARCHAR(120),
    range_flag VARCHAR(30),
    lab_comments VARCHAR(255),
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'VERIFIED', 'RELEASED', 'AMENDED')),
    version_no INTEGER NOT NULL DEFAULT 1,
    entered_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    entered_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    verified_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    verified_at TIMESTAMPTZ,
    released_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    released_at TIMESTAMPTZ,
    amendment_reason VARCHAR(255),
    parent_result_id INTEGER REFERENCES lab_results(result_id) ON DELETE RESTRICT
);

-- 8. Medical discharge summaries (separate from administrative discharge documents)
CREATE TABLE IF NOT EXISTS medical_discharge_summaries (
    summary_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    summary_no VARCHAR(50) NOT NULL UNIQUE,
    patient_id INTEGER NOT NULL REFERENCES patients(patient_id) ON DELETE RESTRICT,
    admission_id INTEGER NOT NULL REFERENCES ipd_admissions(admission_id) ON DELETE RESTRICT,
    treating_doctor_id INTEGER NOT NULL REFERENCES doctors(doctor_id) ON DELETE RESTRICT,
    authored_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    version_no INTEGER NOT NULL DEFAULT 1,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'FINALIZED', 'AMENDED')),
    recorded_diagnoses TEXT NOT NULL,
    treatment_summary TEXT NOT NULL,
    procedures_performed TEXT,
    lab_findings TEXT,
    condition_at_discharge VARCHAR(160) NOT NULL,
    discharge_medications TEXT,
    follow_up_instructions TEXT,
    warning_signs TEXT,
    amendment_reason VARCHAR(255),
    parent_summary_id INTEGER REFERENCES medical_discharge_summaries(summary_id) ON DELETE RESTRICT,
    finalized_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 9. Clinical document registry
CREATE TABLE IF NOT EXISTS clinical_documents (
    document_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    document_uid VARCHAR(60) NOT NULL UNIQUE,
    patient_id INTEGER NOT NULL REFERENCES patients(patient_id) ON DELETE RESTRICT,
    encounter_id INTEGER REFERENCES clinical_encounters(encounter_id) ON DELETE RESTRICT,
    document_type VARCHAR(60) NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    stored_path VARCHAR(255) NOT NULL,
    mime_type VARCHAR(80) NOT NULL,
    file_size_bytes BIGINT NOT NULL CHECK (file_size_bytes > 0),
    sha256_hash VARCHAR(64) NOT NULL,
    uploaded_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    uploaded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    notes VARCHAR(255)
);

-- 10. Least-privilege grants for careplus_app (no DELETE or TRUNCATE)
GRANT SELECT, INSERT, UPDATE ON
    clinical_encounters, clinical_notes, patient_allergies, vital_signs,
    prescriptions, prescription_items, prescription_dispense_logs,
    lab_tests, lab_orders, lab_order_items, lab_specimens, lab_config, lab_results,
    medical_discharge_summaries, clinical_documents
TO careplus_app;

GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO careplus_app;
