-- Phase 20: Hospital Business Intelligence, Expense Management, Budgets & Alerts
-- Non-destructive, versioned migration for CarePlus HMS (PostgreSQL 16)

-- 1. Configurable expense categories
CREATE TABLE IF NOT EXISTS expense_categories (
    category_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    category_code VARCHAR(40) NOT NULL,
    category_name VARCHAR(120) NOT NULL,
    accounting_class VARCHAR(40) NOT NULL DEFAULT 'OPERATING',
    description VARCHAR(255),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (branch_id, category_code),
    UNIQUE (branch_id, category_name)
);

INSERT INTO expense_categories (branch_id, category_code, category_name, accounting_class, description) VALUES
    (1, 'SALARIES', 'Employee Salaries & Stipends', 'PERSONNEL', 'Staff compensation expense'),
    (1, 'DOC_FEES', 'Doctor Professional Fees', 'PERSONNEL', 'Visiting/consultant doctor fees'),
    (1, 'ELECTRICITY', 'Electricity & Power', 'FACILITY', 'Utility power charges'),
    (1, 'WATER', 'Water & Sanitation', 'FACILITY', 'Water utility charges'),
    (1, 'RENT', 'Facility Rent / Lease', 'FACILITY', 'Building lease and rent'),
    (1, 'EQUIP_MAINT', 'Equipment Maintenance', 'EQUIPMENT', 'Biomedical and facility maintenance'),
    (1, 'HOUSEKEEPING', 'Housekeeping & Linen', 'FACILITY', 'Cleaning and sanitation services'),
    (1, 'SECURITY', 'Security Services', 'FACILITY', 'Hospital security services'),
    (1, 'IT_SOFTWARE', 'Internet & Software', 'ADMINISTRATIVE', 'Connectivity and IT subscriptions'),
    (1, 'ADMIN_MISC', 'Administrative & Other Operating', 'ADMINISTRATIVE', 'General operating expenses')
ON CONFLICT (branch_id, category_code) DO NOTHING;

-- 2. Hospital operating expenses
CREATE TABLE IF NOT EXISTS hospital_expenses (
    expense_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    expense_no VARCHAR(50) NOT NULL UNIQUE,
    category_id INTEGER NOT NULL REFERENCES expense_categories(category_id) ON DELETE RESTRICT,
    department_id INTEGER REFERENCES departments(department_id) ON DELETE SET NULL,
    vendor_name VARCHAR(160),
    description VARCHAR(255) NOT NULL,
    expense_date DATE NOT NULL DEFAULT CURRENT_DATE,
    amount NUMERIC(12,2) NOT NULL CHECK (amount >= 0),
    tax_amount NUMERIC(12,2) NOT NULL DEFAULT 0.00 CHECK (tax_amount >= 0),
    total_amount NUMERIC(12,2) NOT NULL CHECK (total_amount >= 0),
    paid_amount NUMERIC(12,2) NOT NULL DEFAULT 0.00 CHECK (paid_amount >= 0),
    status VARCHAR(24) NOT NULL DEFAULT 'DRAFT' CHECK (status IN (
        'DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'PARTIALLY_PAID', 'PAID', 'REJECTED', 'CANCELLED', 'REVERSED'
    )),
    payment_mode VARCHAR(30),
    payment_reference VARCHAR(100),
    supporting_doc_ref VARCHAR(120),
    recorded_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    approved_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    approved_at TIMESTAMPTZ,
    approval_notes VARCHAR(255),
    reversed_expense_id INTEGER REFERENCES hospital_expenses(expense_id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS expense_payments (
    expense_payment_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    expense_id INTEGER NOT NULL REFERENCES hospital_expenses(expense_id) ON DELETE RESTRICT,
    amount NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    payment_date DATE NOT NULL DEFAULT CURRENT_DATE,
    payment_mode VARCHAR(30) NOT NULL,
    payment_reference VARCHAR(100),
    paid_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 3. Employee compensation expense register (tracking only; not statutory payroll)
CREATE TABLE IF NOT EXISTS employee_compensations (
    compensation_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    employee_user_id INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    compensation_period VARCHAR(20) NOT NULL,
    base_amount NUMERIC(12,2) NOT NULL CHECK (base_amount >= 0),
    additional_amount NUMERIC(12,2) NOT NULL DEFAULT 0.00 CHECK (additional_amount >= 0),
    deductions_amount NUMERIC(12,2) NOT NULL DEFAULT 0.00 CHECK (deductions_amount >= 0),
    net_payable NUMERIC(12,2) NOT NULL CHECK (net_payable >= 0),
    expense_id INTEGER REFERENCES hospital_expenses(expense_id) ON DELETE RESTRICT,
    payment_status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (payment_status IN ('PENDING', 'PAID')),
    payment_date DATE,
    recorded_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (branch_id, employee_user_id, compensation_period)
);

-- 4. Hospital budgets
CREATE TABLE IF NOT EXISTS hospital_budgets (
    budget_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    financial_period VARCHAR(20) NOT NULL,
    department_id INTEGER REFERENCES departments(department_id) ON DELETE SET NULL,
    category_id INTEGER NOT NULL REFERENCES expense_categories(category_id) ON DELETE RESTRICT,
    planned_amount NUMERIC(12,2) NOT NULL CHECK (planned_amount >= 0),
    approved_amount NUMERIC(12,2) NOT NULL DEFAULT 0.00 CHECK (approved_amount >= 0),
    version_no INTEGER NOT NULL DEFAULT 1,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    approved_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_active_hospital_budget
    ON hospital_budgets(branch_id, financial_period, COALESCE(department_id, 0), category_id)
    WHERE is_active = TRUE;

-- 5. Configurable business alerts
CREATE TABLE IF NOT EXISTS business_alert_config (
    branch_id INTEGER PRIMARY KEY REFERENCES branches(branch_id) ON DELETE CASCADE,
    high_receivable_threshold NUMERIC(12,2) NOT NULL DEFAULT 10000.00,
    high_occupancy_percent NUMERIC(5,2) NOT NULL DEFAULT 85.00,
    overdue_supplier_days INTEGER NOT NULL DEFAULT 30
);

INSERT INTO business_alert_config (branch_id) VALUES (1) ON CONFLICT (branch_id) DO NOTHING;

CREATE TABLE IF NOT EXISTS business_alerts (
    alert_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    alert_type VARCHAR(50) NOT NULL,
    alert_key VARCHAR(120) NOT NULL,
    severity VARCHAR(20) NOT NULL DEFAULT 'WARNING',
    message VARCHAR(255) NOT NULL,
    metric_value VARCHAR(80),
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'ACKNOWLEDGED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    acknowledged_by INTEGER REFERENCES users(user_id) ON DELETE SET NULL,
    acknowledged_at TIMESTAMPTZ
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_active_business_alert
    ON business_alerts(branch_id, alert_key)
    WHERE status = 'ACTIVE';

-- 6. Reporting performance indexes
CREATE INDEX IF NOT EXISTS idx_invoices_branch_created ON invoices(branch_id, created_at);
CREATE INDEX IF NOT EXISTS idx_payments_created ON payments(created_at);
CREATE INDEX IF NOT EXISTS idx_expenses_branch_date_status ON hospital_expenses(branch_id, expense_date, status);
CREATE INDEX IF NOT EXISTS idx_lab_orders_branch_date ON lab_orders(branch_id, ordered_at, status);
CREATE INDEX IF NOT EXISTS idx_appointments_branch_date ON appointments(branch_id, appointment_date, status);

-- 7. Least-privilege grants for careplus_app (no DELETE or TRUNCATE)
GRANT SELECT, INSERT, UPDATE ON
    expense_categories, hospital_expenses, expense_payments,
    employee_compensations, hospital_budgets, business_alert_config, business_alerts
TO careplus_app;

GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO careplus_app;
