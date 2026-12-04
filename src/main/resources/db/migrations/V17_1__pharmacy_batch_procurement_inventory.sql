-- Phase 17: Advanced Pharmacy, Procurement and Batch-Based Inventory Management
-- Non-destructive, versioned migration for CarePlus HMS (PostgreSQL 16)

-- 1. Configurable medicine categories
CREATE TABLE IF NOT EXISTS medicine_categories (
    category_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    category_name VARCHAR(60) NOT NULL,
    description VARCHAR(255),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (branch_id, category_name)
);

INSERT INTO medicine_categories (branch_id, category_name, description) VALUES
    (1, 'TABLET', 'Oral tablets'),
    (1, 'CAPSULE', 'Oral capsules'),
    (1, 'INJECTION', 'Injectable preparations'),
    (1, 'SYRUP', 'Oral liquids and syrups'),
    (1, 'OINTMENT', 'Topical ointments and creams'),
    (1, 'CONSUMABLE', 'Medical consumables'),
    (1, 'SURGICAL', 'Surgical supplies'),
    (1, 'Analgesic', 'Legacy analgesic category'),
    (1, 'Antibiotic', 'Legacy antibiotic category'),
    (1, 'Antacid', 'Legacy antacid category')
ON CONFLICT (branch_id, category_name) DO NOTHING;

-- 2. Enhance medicines master catalog
ALTER TABLE medicines
    ADD COLUMN IF NOT EXISTS generic_name VARCHAR(150),
    ADD COLUMN IF NOT EXISTS brand_name VARCHAR(150),
    ADD COLUMN IF NOT EXISTS manufacturer VARCHAR(150),
    ADD COLUMN IF NOT EXISTS dosage_strength VARCHAR(60),
    ADD COLUMN IF NOT EXISTS dosage_form VARCHAR(60),
    ADD COLUMN IF NOT EXISTS package_size VARCHAR(60),
    ADD COLUMN IF NOT EXISTS unit_of_measurement VARCHAR(30) NOT NULL DEFAULT 'UNIT',
    ADD COLUMN IF NOT EXISTS storage_requirements VARCHAR(120),
    ADD COLUMN IF NOT EXISTS barcode VARCHAR(80),
    ADD COLUMN IF NOT EXISTS prescription_required BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS is_active BOOLEAN NOT NULL DEFAULT TRUE;

CREATE UNIQUE INDEX IF NOT EXISTS uq_medicines_branch_barcode
    ON medicines(branch_id, barcode)
    WHERE barcode IS NOT NULL;

-- 3. Suppliers
CREATE TABLE IF NOT EXISTS suppliers (
    supplier_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    supplier_code VARCHAR(40) NOT NULL,
    business_name VARCHAR(160) NOT NULL,
    contact_person VARCHAR(120),
    contact_number VARCHAR(30) NOT NULL,
    email VARCHAR(120),
    business_address VARCHAR(255),
    gstin VARCHAR(30),
    licence_reference VARCHAR(80),
    payment_terms VARCHAR(80) DEFAULT 'NET 30',
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (branch_id, supplier_code)
);

-- 4. Batch-based inventory
CREATE TABLE IF NOT EXISTS medicine_batches (
    batch_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    medicine_id INTEGER NOT NULL REFERENCES medicines(medicine_id) ON DELETE RESTRICT,
    supplier_id INTEGER REFERENCES suppliers(supplier_id) ON DELETE RESTRICT,
    manufacturer_batch_no VARCHAR(60) NOT NULL,
    manufacturing_date DATE,
    expiry_date DATE,
    received_qty INTEGER NOT NULL CHECK (received_qty >= 0),
    available_qty INTEGER NOT NULL CHECK (available_qty >= 0 AND available_qty <= received_qty),
    purchase_unit_cost NUMERIC(12,2) CHECK (purchase_unit_cost IS NULL OR purchase_unit_cost >= 0),
    selling_unit_price NUMERIC(12,2) NOT NULL CHECK (selling_unit_price >= 0),
    mrp NUMERIC(12,2) CHECK (mrp IS NULL OR mrp >= 0),
    received_date DATE NOT NULL DEFAULT CURRENT_DATE,
    storage_location VARCHAR(80),
    status VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE'
        CHECK (status IN ('AVAILABLE', 'QUARANTINED', 'EXPIRED', 'RECALLED', 'DAMAGED', 'DEPLETED')),
    is_legacy_incomplete BOOLEAN NOT NULL DEFAULT FALSE,
    quarantine_reason VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_batches_fefo
    ON medicine_batches(branch_id, medicine_id, status, expiry_date, batch_id);

-- 5. Purchase orders
CREATE TABLE IF NOT EXISTS purchase_orders (
    po_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    po_number VARCHAR(50) NOT NULL UNIQUE,
    supplier_id INTEGER NOT NULL REFERENCES suppliers(supplier_id) ON DELETE RESTRICT,
    expected_delivery_date DATE,
    status VARCHAR(24) NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT', 'SUBMITTED', 'APPROVED', 'PARTIALLY_RECEIVED', 'RECEIVED', 'CANCELLED')),
    total_amount NUMERIC(12,2) NOT NULL DEFAULT 0.00 CHECK (total_amount >= 0),
    notes VARCHAR(255),
    created_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    approved_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    approved_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS purchase_order_items (
    po_item_id SERIAL PRIMARY KEY,
    po_id INTEGER NOT NULL REFERENCES purchase_orders(po_id) ON DELETE CASCADE,
    medicine_id INTEGER NOT NULL REFERENCES medicines(medicine_id) ON DELETE RESTRICT,
    ordered_qty INTEGER NOT NULL CHECK (ordered_qty > 0),
    received_qty INTEGER NOT NULL DEFAULT 0 CHECK (received_qty >= 0),
    agreed_unit_cost NUMERIC(12,2) NOT NULL CHECK (agreed_unit_cost >= 0),
    line_total NUMERIC(12,2) NOT NULL CHECK (line_total >= 0)
);

-- 6. Goods receipts (GRN) and supplier payables
CREATE TABLE IF NOT EXISTS goods_receipts (
    grn_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    grn_number VARCHAR(50) NOT NULL UNIQUE,
    po_id INTEGER REFERENCES purchase_orders(po_id) ON DELETE RESTRICT,
    supplier_id INTEGER NOT NULL REFERENCES suppliers(supplier_id) ON DELETE RESTRICT,
    supplier_invoice_no VARCHAR(80) NOT NULL,
    total_amount NUMERIC(12,2) NOT NULL DEFAULT 0.00 CHECK (total_amount >= 0),
    received_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    received_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    notes VARCHAR(255),
    UNIQUE (branch_id, supplier_id, supplier_invoice_no)
);

CREATE TABLE IF NOT EXISTS goods_receipt_items (
    grn_item_id SERIAL PRIMARY KEY,
    grn_id INTEGER NOT NULL REFERENCES goods_receipts(grn_id) ON DELETE CASCADE,
    po_item_id INTEGER REFERENCES purchase_order_items(po_item_id) ON DELETE RESTRICT,
    medicine_id INTEGER NOT NULL REFERENCES medicines(medicine_id) ON DELETE RESTRICT,
    batch_id INTEGER REFERENCES medicine_batches(batch_id) ON DELETE RESTRICT,
    manufacturer_batch_no VARCHAR(60) NOT NULL,
    expiry_date DATE NOT NULL,
    received_qty INTEGER NOT NULL CHECK (received_qty > 0),
    accepted_qty INTEGER NOT NULL CHECK (accepted_qty >= 0 AND accepted_qty <= received_qty),
    rejected_qty INTEGER NOT NULL CHECK (rejected_qty >= 0 AND accepted_qty + rejected_qty = received_qty),
    unit_cost NUMERIC(12,2) NOT NULL CHECK (unit_cost >= 0),
    near_expiry_flagged BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS supplier_invoices (
    supplier_invoice_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    grn_id INTEGER NOT NULL UNIQUE REFERENCES goods_receipts(grn_id) ON DELETE RESTRICT,
    supplier_id INTEGER NOT NULL REFERENCES suppliers(supplier_id) ON DELETE RESTRICT,
    invoice_no VARCHAR(80) NOT NULL,
    total_amount NUMERIC(12,2) NOT NULL CHECK (total_amount >= 0),
    paid_amount NUMERIC(12,2) NOT NULL DEFAULT 0.00 CHECK (paid_amount >= 0),
    credit_amount NUMERIC(12,2) NOT NULL DEFAULT 0.00 CHECK (credit_amount >= 0),
    status VARCHAR(20) NOT NULL DEFAULT 'UNPAID'
        CHECK (status IN ('UNPAID', 'PARTIAL', 'PAID', 'CREDITED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS supplier_payments (
    supplier_payment_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    supplier_invoice_id INTEGER NOT NULL REFERENCES supplier_invoices(supplier_invoice_id) ON DELETE RESTRICT,
    supplier_id INTEGER NOT NULL REFERENCES suppliers(supplier_id) ON DELETE RESTRICT,
    amount NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    payment_date DATE NOT NULL DEFAULT CURRENT_DATE,
    payment_mode VARCHAR(20) NOT NULL,
    reference_no VARCHAR(80),
    paid_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 7. Append-only stock movement ledger
CREATE TABLE IF NOT EXISTS stock_movements (
    movement_id BIGSERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    medicine_id INTEGER NOT NULL REFERENCES medicines(medicine_id) ON DELETE RESTRICT,
    batch_id INTEGER NOT NULL REFERENCES medicine_batches(batch_id) ON DELETE RESTRICT,
    movement_type VARCHAR(30) NOT NULL CHECK (movement_type IN (
        'OPENING_BALANCE', 'PURCHASE_RECEIPT', 'PHARMACY_SALE', 'PATIENT_RETURN',
        'SUPPLIER_RETURN', 'STOCK_ADJUSTMENT', 'DAMAGE', 'EXPIRY', 'RECALL',
        'QUARANTINE', 'TRANSFER_IN', 'TRANSFER_OUT'
    )),
    direction VARCHAR(6) NOT NULL CHECK (direction IN ('IN', 'OUT')),
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    reference_type VARCHAR(40) NOT NULL,
    reference_id VARCHAR(80) NOT NULL,
    reason VARCHAR(255),
    performed_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_stock_movements_med_batch
    ON stock_movements(branch_id, medicine_id, batch_id, created_at DESC);

-- 8. Invoice batch allocations
CREATE TABLE IF NOT EXISTS invoice_batch_allocations (
    allocation_id SERIAL PRIMARY KEY,
    invoice_item_id INTEGER NOT NULL REFERENCES invoice_items(item_id) ON DELETE CASCADE,
    invoice_id INTEGER NOT NULL REFERENCES invoices(invoice_id) ON DELETE CASCADE,
    medicine_id INTEGER NOT NULL REFERENCES medicines(medicine_id) ON DELETE RESTRICT,
    batch_id INTEGER NOT NULL REFERENCES medicine_batches(batch_id) ON DELETE RESTRICT,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    unit_price NUMERIC(12,2) NOT NULL CHECK (unit_price >= 0),
    unit_cost NUMERIC(12,2),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 9. Medicine returns (patient and supplier)
CREATE TABLE IF NOT EXISTS medicine_returns (
    return_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    return_no VARCHAR(50) NOT NULL UNIQUE,
    return_type VARCHAR(24) NOT NULL CHECK (return_type IN ('PATIENT_RETURN', 'SUPPLIER_RETURN')),
    invoice_id INTEGER REFERENCES invoices(invoice_id) ON DELETE RESTRICT,
    batch_id INTEGER NOT NULL REFERENCES medicine_batches(batch_id) ON DELETE RESTRICT,
    medicine_id INTEGER NOT NULL REFERENCES medicines(medicine_id) ON DELETE RESTRICT,
    supplier_id INTEGER REFERENCES suppliers(supplier_id) ON DELETE RESTRICT,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    reason VARCHAR(255) NOT NULL,
    inspection_outcome VARCHAR(40) NOT NULL,
    restocked BOOLEAN NOT NULL DEFAULT FALSE,
    approval_request_id INTEGER REFERENCES financial_approval_requests(request_id) ON DELETE RESTRICT,
    processed_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 10. Stock adjustments & physical counts
CREATE TABLE IF NOT EXISTS stock_adjustments (
    adjustment_id SERIAL PRIMARY KEY,
    branch_id INTEGER NOT NULL DEFAULT 1 REFERENCES branches(branch_id) ON DELETE CASCADE,
    adjustment_no VARCHAR(50) NOT NULL UNIQUE,
    medicine_id INTEGER NOT NULL REFERENCES medicines(medicine_id) ON DELETE RESTRICT,
    batch_id INTEGER NOT NULL REFERENCES medicine_batches(batch_id) ON DELETE RESTRICT,
    expected_qty INTEGER NOT NULL CHECK (expected_qty >= 0),
    counted_qty INTEGER NOT NULL CHECK (counted_qty >= 0),
    difference_qty INTEGER NOT NULL,
    reason_code VARCHAR(40) NOT NULL,
    reason_details VARCHAR(255) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'EXECUTED')),
    requested_by INTEGER NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    approved_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    executed_by INTEGER REFERENCES users(user_id) ON DELETE RESTRICT,
    requested_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    decided_at TIMESTAMPTZ,
    executed_at TIMESTAMPTZ
);

-- 11. Configurable pharmacy alert thresholds
CREATE TABLE IF NOT EXISTS pharmacy_alert_config (
    branch_id INTEGER PRIMARY KEY REFERENCES branches(branch_id) ON DELETE CASCADE,
    threshold_days_1 INTEGER NOT NULL DEFAULT 7,
    threshold_days_2 INTEGER NOT NULL DEFAULT 30,
    threshold_days_3 INTEGER NOT NULL DEFAULT 60,
    threshold_days_4 INTEGER NOT NULL DEFAULT 90,
    near_expiry_grn_days INTEGER NOT NULL DEFAULT 90
);

INSERT INTO pharmacy_alert_config (branch_id) VALUES (1) ON CONFLICT (branch_id) DO NOTHING;

-- 12. Migrate existing medicines into legacy batches (non-destructive, preserving exact stock_qty)
INSERT INTO medicine_batches (
    branch_id, medicine_id, supplier_id, manufacturer_batch_no,
    manufacturing_date, expiry_date, received_qty, available_qty,
    purchase_unit_cost, selling_unit_price, mrp, received_date,
    storage_location, status, is_legacy_incomplete, quarantine_reason
)
SELECT
    COALESCE(m.branch_id, 1),
    m.medicine_id,
    NULL,
    COALESCE(NULLIF(TRIM(m.batch_no), ''), 'LEGACY-' || m.medicine_id),
    NULL,
    m.expiry_date,
    m.stock_qty,
    m.stock_qty,
    NULL,
    m.unit_price,
    NULL,
    CURRENT_DATE,
    'MAIN-PHARMACY',
    CASE
        WHEN m.expiry_date IS NULL THEN 'QUARANTINED'
        WHEN m.expiry_date <= CURRENT_DATE THEN 'EXPIRED'
        WHEN m.stock_qty = 0 THEN 'DEPLETED'
        ELSE 'AVAILABLE'
    END,
    (m.expiry_date IS NULL OR NULLIF(TRIM(m.batch_no), '') IS NULL),
    CASE
        WHEN m.expiry_date IS NULL THEN 'Legacy stock missing expiry date - requires admin review'
        ELSE NULL
    END
FROM medicines m
WHERE NOT EXISTS (
    SELECT 1 FROM medicine_batches mb WHERE mb.medicine_id = m.medicine_id
);

INSERT INTO stock_movements (
    branch_id, medicine_id, batch_id, movement_type, direction,
    quantity, reference_type, reference_id, reason, performed_by
)
SELECT
    mb.branch_id,
    mb.medicine_id,
    mb.batch_id,
    'OPENING_BALANCE',
    'IN',
    mb.received_qty,
    'LEGACY_MIGRATION',
    'LEGACY-BATCH-' || mb.batch_id,
    'Phase 17 migration of pre-existing medicine stock',
    NULL
FROM medicine_batches mb
WHERE mb.received_qty > 0
  AND NOT EXISTS (
    SELECT 1 FROM stock_movements sm
    WHERE sm.batch_id = mb.batch_id AND sm.movement_type = 'OPENING_BALANCE'
  );

-- 13. Least-privilege grants for careplus_app (no DELETE or TRUNCATE)
GRANT SELECT, INSERT, UPDATE ON
    medicine_categories, suppliers, medicine_batches,
    purchase_orders, purchase_order_items,
    goods_receipts, goods_receipt_items,
    supplier_invoices, supplier_payments,
    stock_movements, invoice_batch_allocations,
    medicine_returns, stock_adjustments,
    pharmacy_alert_config
TO careplus_app;

GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO careplus_app;
