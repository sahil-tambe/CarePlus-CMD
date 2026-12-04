# CarePlus HMS (`CarePlus-CMD-v1.1`) — Development Progress

**Last Updated:** 2026-12-04  
**Current Phase:** Phase 17 — Advanced Pharmacy, Procurement & Batch-Based Inventory Management (**Completed**)

---

## Completed Milestones

- **Phases 1–11 (Core Hospital Operations):** Patient registration & search, OPD appointments & queue, billing & payment recording, PDF receipts & UPI QR, pharmacy inventory & billing, IPD admission/discharge, hospital analytics, CSV export, and scheduled database backups.
- **Phase 12 — Security and Authentication (Completed & Verified):** Centralized RBAC, hidden password input, password policy & self-service change, persistent `login_attempts` lockout, staff management, `users.session_version`, `careplus_app` least-privilege, security audit logging + `[17] View Security Audit Logs`.
- **Phase 13 — Patient Management (Completed & Verified):** Extended demographics, deterministic duplicate detection, paginated search, optimistic-locking updates, role-filtered profile & history, guarded status management, and `[18] Patient Management`.
- **Phase 14 — Doctor, Department & Availability Management (Completed & Verified):** `departments`, `doctor_schedules`, `doctor_leaves`, atomic `DOCTOR` user + profile registration, scheduling & leave enforcement, consultation fee snapshots, `[19] Doctor & Department Management`, and `[20] My Doctor Dashboard`.
- **Phase 15 — Advanced Billing, Invoicing & Payment Management (Completed & Verified):**
  - `hospital_services`, `cashier_shifts`, `tax_amount`, `uq_appointment_consultation_invoice`, `receipt_no`, and `verification_status` (`V15_1__billing_catalog_and_shifts.sql`).
  - `BillingRules` (`HALF_UP` `BigDecimal`), appointment-linked consultation billing, multi-item invoicing, split/partial payments, aging buckets, separate invoice & receipt `0600` PDFs, cashier shift reconciliation, financial summary reporting, and `[21] Billing & Payment Management`.
- **Phase 16 — Refunds, Discounts, Financial Approvals & Transaction Reversals (Completed & Verified):**
  - `discount_policies`, `financial_approval_requests`, `refunds`, `credit_notes`, invoice cancellation & credit-note columns, and shift refund columns (`V16_1__financial_approvals_refunds_credit_notes.sql`).
  - Maker-checker approval workflow (`FinancialApprovalRepository`, `FinancialApprovalService`), `[22] Refunds, Discounts & Approvals` submenu, cashier shift cash vs. UPI refund reconciliation, net collection reporting, and `0600` refund/credit-note PDFs.
- **Phase 17 — Advanced Pharmacy, Procurement & Batch-Based Inventory Management (Completed & Verified):**
  - `medicine_categories`, enriched `medicines`, `suppliers`, `medicine_batches`, `purchase_orders`, `purchase_order_items`, `goods_receipts`, `goods_receipt_items`, `supplier_invoices`, `supplier_payments`, `stock_movements`, `invoice_batch_allocations`, `medicine_returns`, `stock_adjustments`, and `pharmacy_alert_config` (`V17_1__pharmacy_batch_procurement_inventory.sql`).
  - FEFO multi-batch dispensing in `BillingService` with prescription guard, concurrent `FOR UPDATE` locking, supplier/PO/GRN workflows, quarantine-default patient returns, supplier returns, maker-checker stock adjustments, configurable 7/30/60/90d expiry alerts, incomplete-cost-aware valuation/margin reports, and `[23] Pharmacy & Inventory Management`.
  - **143/143** offline unit/security tests passing (`Tests run: 155, Failures: 0, Errors: 0, Skipped: 12`) + **12/12** isolated PostgreSQL DB integration tests passing (`CarePlusConcurrencyIntegrationTest` 6/6 + `Phase17PharmacyIntegrationTest` 6/6).

---

## Pending Milestones

- **Phase 18 — Advanced IPD, Bed & Ward Management (Planned)**

---

## Known Technical Debt

- `AuthService`, `StaffManagementService`, and `PatientService` still open a separate connection for some audit inserts (while Phase 14 & 15 repositories use atomic `AuditRepository.insert(conn, ...)`).
- Local `.before-*` and `.bak` backup files exist in the working tree for rollback safety and can be cleaned up after sign-off.
