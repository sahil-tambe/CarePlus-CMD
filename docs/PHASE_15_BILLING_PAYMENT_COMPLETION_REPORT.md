# Phase 15 — Advanced Billing, Invoicing, and Payment Management Completion Report

**Project:** CarePlus HMS (`CarePlus-CMD-v1.1`)  
**Target Environment:** Core Java 17, Maven, PostgreSQL 16, JDBC + HikariCP, BCrypt, macOS CLI  
**Database:** `hms_cmd_manual` (application role: `careplus_app`)  
**Date:** 2026-12-04

---

## 1. Initial Implementation Inspection

- Inspected `BillingService`, `BillingRules`, `InvoiceRepository`, `OutstandingPaymentService`, `PdfReceiptGenerator`, `Invoice`, `InvoiceItem`, `PaymentMode`, and PostgreSQL `invoices`, `invoice_items`, `payments`.
- **Reconciliation Before Migration:** `hms_cmd_manual` had **3 invoices** totaling **INR 691.00** billed and **INR 691.00** paid, matching **3 payments** totaling **INR 691.00**.

## 2. Existing Financial Workflow Findings

- `invoices_check` enforced `total_amount = subtotal - discount` with no `tax_amount` column.
- `appointments` had no DB-level unique guard against duplicate consultation invoices.
- `payments` lacked `receipt_no`, `collected_by`, `shift_id`, and `verification_status` columns.
- `PaymentMode` only had `CASH`, `UPI`, `CARD` (missing `DEBIT_CARD`, `CREDIT_CARD`, `BANK_TRANSFER`, `OTHER`).
- No hospital service catalog (`hospital_services`) or cashier shift reconciliation (`cashier_shifts`) existed.

## 3. Features Implemented

- **Hospital Service & Pricing Catalog (Milestone B):** `HospitalService`, `ServiceCatalogRepository`, `ServiceCatalogService` supporting unique service codes, categories, explicit configurable tax rates, department linkage, price updates (without altering historical invoices), and activation/deactivation.
- **Appointment-Linked OPD Billing (Milestone C):** `BillingService.createAppointmentConsultationInvoice(...)` locks the appointment row, blocks cancelled appointments, uses the `appointments.consultation_fee` snapshot, and enforces uniqueness via `uq_appointment_consultation_invoice`.
- **Multi-Item Hospital Invoices (Milestone D):** `BillingRules` and `BillingService` support multi-item invoices with `BigDecimal` `HALF_UP` rounding, explicit `tax_amount`, discount <= subtotal validation, and atomic pharmacy stock deduction.
- **Advanced & Split Payments (Milestone E):** `PaymentMode` expanded (`CASH`, `UPI`, `CARD`, `DEBIT_CARD`, `CREDIT_CARD`, `BANK_TRANSFER`, `OTHER`); `OutstandingPaymentService.recordSplitPayments(...)` records single or split payments atomically with `FOR UPDATE` row locking, duplicate-reference prevention, overpayment prevention, `receipt_no` generation, and `MANUALLY_VERIFIED` status (no false UPI gateway claims).
- **Outstanding Balance & Aging (Milestone F):** `InvoiceRepository.findOutstandingAll(...)` and `ConsoleMenu` option 8 bucket unpaid/partial invoices by age from invoice `created_at` (`0-7 days`, `8-30 days`, `31-60 days`, `>60 days`).
- **Separate Invoice & Receipt PDFs (Milestone G):** `PdfReceiptGenerator.generateInvoicePdf(...)` and `generatePaymentReceiptPdf(...)` generate separate `0600` PDFs, supporting reprinting without creating duplicate payments.
- **Cashier Shift Reconciliation (Milestone H):** `CashierShift`, `CashierShiftRepository`, `CashierShiftService` support opening cash, shift-scoped payment totals, physical cash reconciliation (`expected = opening + CASH collections`), and discrepancy recording (`CASH_DISCREPANCY_RECORDED`).
- **Financial Reporting & CMD `[21]` (Milestones J & K):** `FinancialReportSummary` and `[21] Billing & Payment Management` submenu (15 options).

## 4. Database Migrations

- **Pre-migration Backup:** `backups/pre_phase15_hms_cmd_manual.sql` (59 KB, `0600` permissions).
- **Applied Migration (`V15_1__billing_catalog_and_shifts.sql`):**
  - Created `hospital_services` and `cashier_shifts` (with `uq_open_cashier_shift`).
  - Extended `invoices` (`tax_amount`, `created_by`, `is_consultation_invoice`, `department_id`, updated `invoices_check`, `uq_appointment_consultation_invoice`).
  - Extended `payments` (`receipt_no`, `collected_by`, `shift_id`, `verification_status`, `uq_payments_receipt_no`).
  - Granted `SELECT, INSERT, UPDATE` on new tables and `USAGE, SELECT` on new sequences to `careplus_app`.

## 5. Financial Calculation and Rounding Rules

- All monetary values use `BigDecimal` with `RoundingMode.HALF_UP` to 2 decimal places (`BillingRules.money` / `roundCurrency`).
- `netTotal = subtotal - discount + taxAmount`; `balanceDue = totalAmount - waivedAmount - paidAmount`.

## 6. Invoice Lifecycle

- Supports `UNPAID`, `PARTIAL`, `PAID`, and `WAIVED` (preserved compatibly with `invoices_check`), with `Consultation` uniqueness enforced per `appointment_id` and `Admission` uniqueness enforced per `admission_id`.

## 7. Payment Lifecycle

- Payments validate `amount > 0`, `amount <= balanceDue` under `SELECT ... FOR UPDATE`, require bank-confirmed UTR for `UPI` (rejecting `PENDING`/`UNVERIFIED`), assign `RCPT-YYYYMMDD-XXXXXXXX`, and link to the cashier's active `OPEN` shift if present.

## 8. Duplicate Billing Prevention

- Consultation invoices: `uq_appointment_consultation_invoice` partial unique index on `invoices(appointment_id) WHERE appointment_id IS NOT NULL AND is_consultation_invoice = TRUE`.
- IPD admission invoices: `uq_admission_invoice`.
- UPI references: `uq_upi_reference`.

## 9. Outstanding Payment Workflow

- Search/view unpaid and partial invoices (`[21] -> 8`), collect single or split payments (`[21] -> 5/6`), view invoice payment history (`[21] -> 7`), and print separate payment receipt PDFs (`[21] -> 10`).

## 10. Service Catalog Workflow

- `ADMIN` creates/updates/toggles services (`[21] -> 11`); `RECEPTION` and `BILLING` can view/search active services.

## 11. Cashier Reconciliation Workflow

- Open shift (`[21] -> 12`), view live payment-mode breakdown (`[21] -> 13`), close shift (`[21] -> 14`) with counted physical cash; non-cash modes (UPI/CARD/BANK_TRANSFER) are excluded from physical cash expected total.

## 12. Permission Matrix

| Permission / Option | ADMIN | RECEPTION | DOCTOR | PHARMACIST | BILLING |
| --- | :---: | :---: | :---: | :---: | :---: |
| `CREATE_INVOICE` (`[21]`) | ✅ | ✅ | ❌ | ✅ (Pharmacy only) | ✅ |
| `NON_PHARMACY_BILLING` | ✅ | ✅ | ❌ | ❌ | ✅ |
| `MANAGE_SERVICES` | ✅ | ❌ | ❌ | ❌ | ❌ |
| `MANAGE_CASHIER_SHIFTS` | ✅ | ✅ | ❌ | ❌ | ✅ |
| `VIEW_FINANCIAL_REPORTS` | ✅ | ❌ | ❌ | ❌ | ✅ |

## 13. Financial Audit Protections

- `ServiceCatalogRepository` and `CashierShiftRepository` record `AuditAction` entries atomically inside the same JDBC transaction via `AuditRepository.insert(conn, ...)`.
- Reprinting invoices/receipts logs `INVOICE_REPRINTED` / `RECEIPT_REPRINTED`.
- No card numbers, PINs, CVVs, or passwords are stored or logged.

## 14. Files Created and Modified

- **Created:** `V15_1__billing_catalog_and_shifts.sql`, `HospitalService.java`, `PaymentRecord.java`, `CashierShift.java`, `FinancialReportSummary.java`, `ServiceCatalogRepository.java`, `CashierShiftRepository.java`, `ServiceCatalogService.java`, `CashierShiftService.java`, `Phase15BillingTest.java`, `docs/PHASE_15_BILLING_PAYMENT_COMPLETION_REPORT.md`.
- **Modified (with `.before-phase15` backups):** `PaymentMode.java`, `Invoice.java`, `AuditAction.java`, `Permission.java`, `RolePermissionPolicy.java`, `MenuAction.java`, `BillingRules.java`, `InvoiceRepository.java`, `BillingService.java`, `OutstandingPaymentService.java`, `PdfReceiptGenerator.java`, `ConsoleMenu.java`, `RolePermissionPolicyTest.java`.

## 15. Exact Test Commands and Results

- **Offline Regression & Unit Suite (`HMS_RUN_DB_TESTS=false mvn clean test`):**
  - **Total:** 135 | **Passed:** 129 | **Failures:** 0 | **Errors:** 0 | **Skipped:** 6 (`CarePlusConcurrencyIntegrationTest`) | **Result:** `BUILD SUCCESS`

## 16. Isolated Database Integration Results

- **Isolated DB Suite (`HMS_TEST_DB_URL=jdbc:postgresql://localhost:5432/hms_cmd_test HMS_DB_USERNAME=careplus_app ... mvn test -Dtest=CarePlusConcurrencyIntegrationTest`):**
  - **Total:** 6 | **Passed:** 6 | **Failures:** 0 | **Errors:** 0 | **Skipped:** 0 | **Result:** `BUILD SUCCESS` (temporary `hms_cmd_test` dropped afterward).

## 17. PDF Document Verification

- `Phase15BillingTest.generatesValidPdfInvoiceAndPaymentReceiptWithSyntheticData` generated both an invoice PDF and a separate payment receipt PDF, verified non-empty size (> 100 bytes) and `%PDF-` header magic bytes, and cleaned up synthetic test artifacts.

## 18. Remaining Limitations

- Full refunds, invoice voiding, and multi-tier discount approval workflows are intentionally deferred to Phase 16.
- `Phase15BillingTest` tests service catalog, rules, shifts, PDFs, and RBAC with in-memory stubs; live SQL execution for `createAppointmentConsultationInvoice` and `generateFinancialReport` should be exercised via `./start.sh`.

## 19. Manual Verification Checklist

1. Run `./start.sh`, log in as `admin`, open `[21] -> 11` and add a service (e.g., `LAB-CBC`, INR 450.00).
2. Open a cashier shift (`[21] -> 12`), create an appointment consultation invoice (`[21] -> 1`), and verify duplicate consultation billing for the same appointment is blocked.
3. Collect a split payment (`[21] -> 5`), reprint both the invoice (`[21] -> 9`) and payment receipt (`[21] -> 10`), and close the shift (`[21] -> 14`).
4. View the date-range financial summary (`[21] -> 15`).

## 20. Rollback Instructions

1. Restore `.before-phase15` backups of modified files if reverting Phase 15.
2. Restore `hms_cmd_manual` from `backups/pre_phase15_hms_cmd_manual.sql` only with explicit authorization.
3. Re-run `HMS_RUN_DB_TESTS=false mvn clean test`.
