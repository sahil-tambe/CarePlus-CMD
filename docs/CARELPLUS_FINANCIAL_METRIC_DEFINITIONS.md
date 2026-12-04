# CarePlus HMS — Financial & Operational Metric Definitions (Phase 20)

**Zone / Date Boundary Rule:** All period-bounded timestamp and date queries use `Asia/Kolkata` (`ZoneId.of("Asia/Kolkata")`) with inclusive start (`from 00:00:00`) and exclusive next-day end (`to + 1d 00:00:00`) for timestamps, and inclusive `[from, to]` for `DATE` columns (`expense_date`, `appointment_date`, `payment_date`).

---

## 1. Billing & Revenue Metrics
- **Gross Billed:** `SUM(subtotal + COALESCE(tax_amount, 0))` across `invoices` where `status NOT IN ('CANCELLED', 'VOID')` in the period.
- **Approved Discounts:** `SUM(COALESCE(discount, 0))` across non-cancelled/non-void invoices in the period.
- **Credit Notes:** `SUM(COALESCE(credit_note_amount, 0))` across non-cancelled/non-void invoices in the period.
- **Waived Amounts:** `SUM(COALESCE(waived_amount, 0))` across non-cancelled/non-void invoices in the period.
- **Adjusted Billed:** `SUM(GREATEST(total_amount - COALESCE(credit_note_amount, 0), 0))` across non-cancelled/non-void invoices in the period.
- **Revenue by Channel:** Invoices classified mutually exclusively as `IPD` (`admission_id IS NOT NULL`), `OPD` (`appointment_id IS NOT NULL`), `LAB` (linked via `lab_orders.invoice_id`), `PHARMACY` (contains `invoice_items.item_type = 'MEDICINE'`), or `GENERAL`.

## 2. Collections, Refunds & Receivables
- **Gross Collections:** `SUM(amount)` from `payments` where `COALESCE(verification_status, 'VERIFIED') = 'VERIFIED'` in the period.
- **Verified Refunds:** `SUM(refund_amount)` from `refunds` where `COALESCE(verification_status, 'VERIFIED') = 'VERIFIED'` in the period.
- **Net Collections:** `Gross Collections - Verified Refunds`.
- **Outstanding Patient Receivables (Point-in-Time):** `SUM(GREATEST(total_amount - COALESCE(credit_note_amount, 0) - COALESCE(paid_amount, 0), 0))` across `invoices` where `status NOT IN ('CANCELLED', 'VOID', 'PAID')`.
- **Receivables Aging Buckets:** `CURRENT_DATE - created_at::date` grouped into `0-30 days`, `31-60 days`, `61-90 days`, and `90+ days`.

## 3. Expenses, Compensation, Payables & Advances
- **Operating Expenses Approved:** `SUM(total_amount)` from `hospital_expenses` where `status IN ('APPROVED', 'PARTIALLY_PAID', 'PAID')` and `expense_date` is in `[from, to]`. Reversed (`REVERSED`), rejected, and draft/pending expenses are excluded.
- **Expense Payments Made:** `SUM(amount)` from `expense_payments` where `payment_date` is in `[from, to]`.
- **Employee Compensation Linkage:** `employee_compensations` automatically creates a linked `SALARIES` row in `hospital_expenses` (`expense_id`) so staff/doctor payroll is never double-counted in operating expenses.
- **Supplier Outstanding Balances (Point-in-Time):** `SUM(GREATEST(total_amount - COALESCE(paid_amount, 0) - COALESCE(credit_amount, 0), 0))` from `supplier_invoices` where `status <> 'CANCELLED'`.
- **Patient Advance Balances Held (Point-in-Time):** `SUM(amount)` from `ipd_advances` where `status = 'UNALLOCATED'`.

## 4. Cash Flow & Profitability
- **Cash Flow Net Recorded Movement:** `Verified Patient Collections + IPD Advances Received (status <> 'CANCELLED') - Verified Refunds - Supplier Payments Outflow - Operating Expense Payments Outflow`.
- **Known Pharmacy COGS:** `SUM(iba.quantity * iba.unit_cost)` across `invoice_batch_allocations` joined to non-cancelled invoices where `iba.unit_cost IS NOT NULL`.
- **Incomplete COGS Flag (`cogsIncomplete`):** `true` if any `invoice_batch_allocations` row in the period has `unit_cost IS NULL` or `medicine_batches.is_legacy_incomplete = TRUE`, OR if any `MEDICINE` `invoice_items` row lacks an `invoice_batch_allocations` row.
- **Estimated Operating Surplus/Deficit:** `Adjusted Billed Income - Known COGS - Approved Operating Expenses` (explicitly labeled as an accrual-approximation and flagged when COGS is incomplete).

## 5. Operational & Cross-Module Reconciliation
- **Bed Occupancy Rate %:** `occupiedBeds * 100.0 / (availableBeds + occupiedBeds)` across active `beds`.
- **Average Length of Stay (ALOS):** `AVG(EXTRACT(EPOCH FROM (discharged_at - admitted_at)) / 86400.0)` for discharged `ipd_admissions` in the period.
- **Lab Turnaround Time (TAT):** `AVG(EXTRACT(EPOCH FROM (lab_results.released_at - lab_orders.ordered_at)) / 3600.0)` for `RELEASED` lab results.
- **Cross-Module Reconciliation:** Compares `invoices` net/paid/outstanding totals against `payments` + allocated `ipd_advances`, `supplier_invoices` against settled/outstanding, `hospital_expenses.paid_amount` against `SUM(expense_payments.amount)`, and `medicines.stock_qty` against `SUM(medicine_batches.available_qty)` (`status = 'ACTIVE'`).
