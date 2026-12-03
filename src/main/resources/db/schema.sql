-- ==============================================================================
-- CarePlus Hospital Management System - Database Schema (PostgreSQL)
-- ==============================================================================

-- 1. Branches Table
CREATE TABLE IF NOT EXISTS branches (
    branch_id SERIAL PRIMARY KEY,
    hospital_name VARCHAR(150) NOT NULL,
    branch_name VARCHAR(100) NOT NULL,
    address TEXT,
    phone VARCHAR(20),
    reg_no VARCHAR(50),
    upi_id VARCHAR(100),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 2. Users Table
CREATE TABLE IF NOT EXISTS users (
    user_id SERIAL PRIMARY KEY,
    branch_id INT REFERENCES branches(branch_id) ON DELETE CASCADE,
    username VARCHAR(50) UNIQUE NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    full_name VARCHAR(100) NOT NULL,
    role VARCHAR(30) NOT NULL,
    is_active BOOLEAN DEFAULT TRUE,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 3. Doctors Table
CREATE TABLE IF NOT EXISTS doctors (
    doctor_id SERIAL PRIMARY KEY,
    branch_id INT REFERENCES branches(branch_id) ON DELETE CASCADE,
    user_id INT REFERENCES users(user_id) ON DELETE SET NULL,
    full_name VARCHAR(100) NOT NULL,
    specialization VARCHAR(100) NOT NULL,
    qualification VARCHAR(100),
    new_visit_fee NUMERIC(10, 2) NOT NULL DEFAULT 0.00,
    followup_fee NUMERIC(10, 2) NOT NULL DEFAULT 0.00,
    room_no VARCHAR(20),
    is_active BOOLEAN DEFAULT TRUE,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 4. Patients Table
CREATE TABLE IF NOT EXISTS patients (
    patient_id SERIAL PRIMARY KEY,
    branch_id INT DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    uhid VARCHAR(50) UNIQUE NOT NULL,
    abha_id VARCHAR(50),
    full_name VARCHAR(100) NOT NULL,
    phone VARCHAR(20) NOT NULL,
    age INT,
    gender VARCHAR(10),
    blood_group VARCHAR(10),
    allergies TEXT,
    referral_source VARCHAR(100) DEFAULT 'Walk-in',
    address TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 5. Appointments Table
CREATE TABLE IF NOT EXISTS appointments (
    appointment_id SERIAL PRIMARY KEY,
    branch_id INT NOT NULL REFERENCES branches(branch_id) ON DELETE CASCADE,
    patient_id INT NOT NULL REFERENCES patients(patient_id) ON DELETE CASCADE,
    doctor_id INT NOT NULL REFERENCES doctors(doctor_id) ON DELETE RESTRICT,
    appointment_date DATE NOT NULL,
    slot_time TIME NOT NULL,
    token_no INT NOT NULL,
    visit_type VARCHAR(20) NOT NULL,
    chief_complaint TEXT,
    status VARCHAR(20) NOT NULL DEFAULT 'BOOKED',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 6. Medicines (Pharmacy) Table
CREATE TABLE IF NOT EXISTS medicines (
    medicine_id SERIAL PRIMARY KEY,
    branch_id INT REFERENCES branches(branch_id) ON DELETE CASCADE,
    sku_code VARCHAR(50) UNIQUE NOT NULL,
    name VARCHAR(150) NOT NULL,
    category VARCHAR(50),
    batch_no VARCHAR(50),
    expiry_date DATE,
    unit_price NUMERIC(10, 2) NOT NULL DEFAULT 0.00,
    stock_qty INT NOT NULL DEFAULT 0 CHECK(stock_qty >= 0),
    reorder_level INT NOT NULL DEFAULT 10,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 7. Beds (IPD) Table
CREATE TABLE IF NOT EXISTS beds (
    bed_id SERIAL PRIMARY KEY,
    branch_id INT REFERENCES branches(branch_id) ON DELETE CASCADE,
    ward_name VARCHAR(50) NOT NULL,
    bed_number VARCHAR(20) NOT NULL,
    daily_rate NUMERIC(10, 2) NOT NULL DEFAULT 0.00,
    status VARCHAR(20) DEFAULT 'AVAILABLE',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    UNIQUE(branch_id, ward_name, bed_number)
);

-- 8. IPD Admissions Table
CREATE TABLE IF NOT EXISTS ipd_admissions (
    admission_id SERIAL PRIMARY KEY,
    branch_id INT DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    patient_id INT NOT NULL REFERENCES patients(patient_id) ON DELETE CASCADE,
    doctor_id INT NOT NULL REFERENCES doctors(doctor_id) ON DELETE RESTRICT,
    bed_id INT NOT NULL REFERENCES beds(bed_id) ON DELETE RESTRICT,
    admitted_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    discharged_at TIMESTAMP,
    admission_notes TEXT,
    status VARCHAR(20) DEFAULT 'ADMITTED',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_doctor_slot ON appointments(doctor_id, appointment_date, slot_time) WHERE status <> 'CANCELLED';
CREATE UNIQUE INDEX IF NOT EXISTS uq_doctor_daily_token ON appointments(doctor_id, appointment_date, token_no) WHERE status <> 'CANCELLED';
CREATE UNIQUE INDEX IF NOT EXISTS uq_bed_active_adm ON ipd_admissions(bed_id) WHERE status = 'ADMITTED';
CREATE UNIQUE INDEX IF NOT EXISTS uq_patient_active_adm ON ipd_admissions(patient_id) WHERE status = 'ADMITTED';


-- 9. Invoices Table
CREATE TABLE IF NOT EXISTS invoices (
    invoice_id SERIAL PRIMARY KEY,
    invoice_no VARCHAR(50) UNIQUE NOT NULL,
    branch_id INT NOT NULL REFERENCES branches(branch_id) ON DELETE CASCADE,
    patient_id INT NOT NULL REFERENCES patients(patient_id) ON DELETE RESTRICT,
    appointment_id INT REFERENCES appointments(appointment_id) ON DELETE SET NULL,
    admission_id INT REFERENCES ipd_admissions(admission_id) ON DELETE RESTRICT,
    subtotal NUMERIC(10, 2) NOT NULL DEFAULT 0.00,
    discount NUMERIC(10, 2) NOT NULL DEFAULT 0.00,
    waived_amount NUMERIC(10, 2) NOT NULL DEFAULT 0.00,
    total_amount NUMERIC(10, 2) NOT NULL DEFAULT 0.00,
    paid_amount NUMERIC(10, 2) NOT NULL DEFAULT 0.00,
    status VARCHAR(20) NOT NULL DEFAULT 'UNPAID',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CHECK(subtotal >= 0 AND discount >= 0 AND waived_amount >= 0 AND paid_amount >= 0 AND total_amount = subtotal - discount AND waived_amount + paid_amount <= total_amount)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_admission_invoice ON invoices(admission_id) WHERE admission_id IS NOT NULL;

-- 10. Invoice Items Table
CREATE TABLE IF NOT EXISTS invoice_items (
    item_id SERIAL PRIMARY KEY,
    invoice_id INT NOT NULL REFERENCES invoices(invoice_id) ON DELETE CASCADE,
    item_type VARCHAR(30) NOT NULL,
    medicine_id INT REFERENCES medicines(medicine_id) ON DELETE SET NULL,
    description VARCHAR(255) NOT NULL,
    quantity INT NOT NULL DEFAULT 1 CHECK(quantity > 0),
    unit_price NUMERIC(10, 2) NOT NULL DEFAULT 0.00,
    line_total NUMERIC(10, 2) NOT NULL DEFAULT 0.00
);

-- 11. Payments Table
CREATE TABLE IF NOT EXISTS payments (
    payment_id SERIAL PRIMARY KEY,
    invoice_id INT NOT NULL REFERENCES invoices(invoice_id) ON DELETE CASCADE,
    amount NUMERIC(10, 2) NOT NULL CHECK(amount > 0),
    payment_mode VARCHAR(30) NOT NULL,
    reference_no VARCHAR(100),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 12. Audit Logs Table
CREATE TABLE IF NOT EXISTS audit_logs (
    log_id SERIAL PRIMARY KEY,
    user_id INT,
    action VARCHAR(50) NOT NULL,
    entity_type VARCHAR(50) NOT NULL,
    entity_id VARCHAR(100),
    details TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Fresh single-branch installation constraints. Existing installations require migration.
CREATE UNIQUE INDEX IF NOT EXISTS uq_upi_reference ON payments (upper(trim(reference_no))) WHERE payment_mode = 'UPI';
CREATE INDEX IF NOT EXISTS ix_invoices_patient ON invoices(patient_id);
CREATE INDEX IF NOT EXISTS ix_payments_invoice ON payments(invoice_id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_branch_name ON branches(hospital_name, branch_name);
CREATE UNIQUE INDEX IF NOT EXISTS uq_doctor_name_branch ON doctors(branch_id, full_name);
