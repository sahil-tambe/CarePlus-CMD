-- Phase 15 Non-Destructive Migration:
-- Hospital Service Catalog, Cashier Shifts, Tax/Audit Invoice Fields, Consultation Duplicate Guard, Payment Receipt Metadata

CREATE TABLE IF NOT EXISTS hospital_services (
    service_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    service_code VARCHAR(30) NOT NULL,
    service_name VARCHAR(150) NOT NULL,
    category VARCHAR(40) NOT NULL,
    description TEXT,
    standard_price NUMERIC(10,2) NOT NULL CHECK (standard_price >= 0),
    tax_rate_percent NUMERIC(5,2) NOT NULL DEFAULT 0.00 CHECK (tax_rate_percent >= 0 AND tax_rate_percent <= 100),
    department_id INTEGER NULL REFERENCES departments(department_id) ON DELETE SET NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    effective_from DATE NULL,
    effective_to DATE NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_hospital_services_code
    ON hospital_services (branch_id, UPPER(service_code));

CREATE TABLE IF NOT EXISTS cashier_shifts (
    shift_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    cashier_user_id INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    opened_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    opening_cash NUMERIC(10,2) NOT NULL DEFAULT 0.00 CHECK (opening_cash >= 0),
    closed_at TIMESTAMPTZ NULL,
    expected_cash NUMERIC(10,2) NULL,
    actual_cash NUMERIC(10,2) NULL CHECK (actual_cash IS NULL OR actual_cash >= 0),
    cash_difference NUMERIC(10,2) NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'CLOSED')),
    reviewed_by INTEGER NULL REFERENCES users(user_id) ON DELETE SET NULL,
    notes VARCHAR(255) NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_open_cashier_shift
    ON cashier_shifts (branch_id, cashier_user_id)
    WHERE status = 'OPEN';

ALTER TABLE invoices
    ADD COLUMN IF NOT EXISTS tax_amount NUMERIC(10,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS created_by INTEGER NULL REFERENCES users(user_id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS is_consultation_invoice BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS department_id INTEGER NULL REFERENCES departments(department_id) ON DELETE SET NULL;

ALTER TABLE invoices DROP CONSTRAINT IF EXISTS invoices_check;
ALTER TABLE invoices
    ADD CONSTRAINT invoices_check
    CHECK (subtotal >= 0 AND discount >= 0 AND tax_amount >= 0 AND waived_amount >= 0 AND paid_amount >= 0
           AND total_amount = (subtotal - discount + tax_amount)
           AND (waived_amount + paid_amount) <= total_amount);

CREATE UNIQUE INDEX IF NOT EXISTS uq_appointment_consultation_invoice
    ON invoices (appointment_id)
    WHERE appointment_id IS NOT NULL AND is_consultation_invoice = TRUE;

ALTER TABLE payments
    ADD COLUMN IF NOT EXISTS receipt_no VARCHAR(60) NULL,
    ADD COLUMN IF NOT EXISTS collected_by INTEGER NULL REFERENCES users(user_id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS shift_id INTEGER NULL REFERENCES cashier_shifts(shift_id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS verification_status VARCHAR(30) NOT NULL DEFAULT 'MANUALLY_VERIFIED';

CREATE UNIQUE INDEX IF NOT EXISTS uq_payments_receipt_no
    ON payments (receipt_no)
    WHERE receipt_no IS NOT NULL;

GRANT SELECT, INSERT, UPDATE ON TABLE hospital_services, cashier_shifts TO careplus_app;
GRANT USAGE, SELECT ON SEQUENCE hospital_services_service_id_seq, cashier_shifts_shift_id_seq TO careplus_app;
