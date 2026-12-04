-- Phase 16 Non-Destructive Migration:
-- Discount Policies, Financial Approval Requests, Refunds, Credit Notes, Invoice Cancellation Metadata, Shift Refund Totals

CREATE TABLE IF NOT EXISTS discount_policies (
    policy_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    policy_name VARCHAR(80) NOT NULL,
    max_auto_percent NUMERIC(5,2) NOT NULL DEFAULT 5.00 CHECK (max_auto_percent >= 0 AND max_auto_percent <= 100),
    max_approval_percent NUMERIC(5,2) NOT NULL DEFAULT 20.00 CHECK (max_approval_percent >= 0 AND max_approval_percent <= 100),
    max_fixed_amount NUMERIC(10,2) NOT NULL DEFAULT 5000.00 CHECK (max_fixed_amount >= 0),
    allow_waiver BOOLEAN NOT NULL DEFAULT TRUE,
    service_category VARCHAR(40) NULL,
    department_id INTEGER NULL REFERENCES departments(department_id) ON DELETE SET NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    updated_by INTEGER NULL REFERENCES users(user_id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_discount_policy_name
    ON discount_policies (branch_id, UPPER(policy_name));

INSERT INTO discount_policies (branch_id, policy_name, max_auto_percent, max_approval_percent, max_fixed_amount, allow_waiver, is_active)
VALUES (1, 'DEFAULT_CONSERVATIVE', 5.00, 20.00, 5000.00, TRUE, TRUE)
ON CONFLICT DO NOTHING;

CREATE TABLE IF NOT EXISTS financial_approval_requests (
    request_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    request_type VARCHAR(30) NOT NULL CHECK (request_type IN ('DISCOUNT', 'REFUND', 'INVOICE_CANCELLATION', 'INVOICE_WAIVER', 'FINANCIAL_ADJUSTMENT')),
    invoice_id INTEGER NOT NULL REFERENCES invoices(invoice_id) ON DELETE RESTRICT,
    payment_id INTEGER NULL REFERENCES payments(payment_id) ON DELETE RESTRICT,
    requested_amount NUMERIC(10,2) NOT NULL DEFAULT 0.00 CHECK (requested_amount >= 0),
    discount_percent NUMERIC(5,2) NULL CHECK (discount_percent IS NULL OR (discount_percent >= 0 AND discount_percent <= 100)),
    target_snapshot_amount NUMERIC(10,2) NOT NULL DEFAULT 0.00,
    reason VARCHAR(255) NOT NULL,
    requested_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    requested_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    decided_by INTEGER NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    decided_at TIMESTAMPTZ NULL,
    decision_notes VARCHAR(255) NULL,
    executed_by INTEGER NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    executed_at TIMESTAMPTZ NULL,
    expires_at TIMESTAMPTZ NOT NULL DEFAULT (CURRENT_TIMESTAMP + INTERVAL '7 days'),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'EXECUTED', 'CANCELLED', 'EXPIRED')),
    version INTEGER NOT NULL DEFAULT 1
);

CREATE INDEX IF NOT EXISTS idx_fin_approvals_status
    ON financial_approval_requests (branch_id, status, requested_at DESC);

CREATE TABLE IF NOT EXISTS refunds (
    refund_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    invoice_id INTEGER NOT NULL REFERENCES invoices(invoice_id) ON DELETE RESTRICT,
    payment_id INTEGER NOT NULL REFERENCES payments(payment_id) ON DELETE RESTRICT,
    approval_request_id INTEGER NULL REFERENCES financial_approval_requests(request_id) ON DELETE RESTRICT,
    refund_no VARCHAR(60) NOT NULL,
    refund_amount NUMERIC(10,2) NOT NULL CHECK (refund_amount > 0),
    refund_mode VARCHAR(30) NOT NULL,
    reason VARCHAR(255) NOT NULL,
    external_reference VARCHAR(100) NULL,
    verification_status VARCHAR(30) NOT NULL DEFAULT 'MANUALLY_VERIFIED',
    requested_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    approved_by INTEGER NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    executed_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    shift_id INTEGER NULL REFERENCES cashier_shifts(shift_id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_refunds_refund_no
    ON refunds (refund_no);

CREATE INDEX IF NOT EXISTS idx_refunds_payment
    ON refunds (payment_id);

CREATE TABLE IF NOT EXISTS credit_notes (
    credit_note_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    credit_note_no VARCHAR(60) NOT NULL,
    invoice_id INTEGER NOT NULL REFERENCES invoices(invoice_id) ON DELETE RESTRICT,
    approval_request_id INTEGER NULL REFERENCES financial_approval_requests(request_id) ON DELETE RESTRICT,
    amount NUMERIC(10,2) NOT NULL CHECK (amount > 0),
    reason VARCHAR(255) NOT NULL,
    created_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    status VARCHAR(20) NOT NULL DEFAULT 'ISSUED' CHECK (status IN ('ISSUED', 'APPLIED', 'CANCELLED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_credit_notes_no
    ON credit_notes (credit_note_no);

ALTER TABLE invoices
    ADD COLUMN IF NOT EXISTS credit_note_amount NUMERIC(10,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS cancelled_at TIMESTAMPTZ NULL,
    ADD COLUMN IF NOT EXISTS cancelled_by INTEGER NULL REFERENCES users(user_id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS cancellation_reason VARCHAR(255) NULL;

ALTER TABLE invoices DROP CONSTRAINT IF EXISTS invoices_check;
ALTER TABLE invoices
    ADD CONSTRAINT invoices_check
    CHECK (subtotal >= 0 AND discount >= 0 AND tax_amount >= 0 AND waived_amount >= 0
           AND paid_amount >= 0 AND credit_note_amount >= 0
           AND total_amount = (subtotal - discount + tax_amount));

ALTER TABLE cashier_shifts
    ADD COLUMN IF NOT EXISTS cash_refunds NUMERIC(10,2) NOT NULL DEFAULT 0.00,
    ADD COLUMN IF NOT EXISTS total_refunds NUMERIC(10,2) NOT NULL DEFAULT 0.00;

GRANT SELECT, INSERT, UPDATE ON TABLE discount_policies, financial_approval_requests, refunds, credit_notes TO careplus_app;
GRANT USAGE, SELECT ON SEQUENCE discount_policies_policy_id_seq, financial_approval_requests_request_id_seq, refunds_refund_id_seq, credit_notes_credit_note_id_seq TO careplus_app;
