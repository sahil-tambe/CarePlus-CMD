# CarePlus HMS (`CarePlus-CMD-v1.1`) — Phase 16 Completion Report: Refunds, Discounts, Financial Approvals & Transaction Reversals

**Status:** Completed & Verified  
**Date:** 2026-12-04  
**Project Root:** `/Users/sahil/Desktop/CarePlus-CMD-v1.1`  
**Active Development Database:** `hms_cmd_manual` (PostgreSQL 16, least-privilege role `careplus_app`)

---

## 1. Executive Summary
Phase 16 introduces commercial-grade **maker-checker financial governance**, **policy-bounded discounts & waivers**, **payment refunds**, **unpaid invoice cancellations**, **credit notes**, **cashier shift refund reconciliation**, and **net collection reporting** into CarePlus HMS while preserving all existing Phase 1–15 hospital data (`hms_cmd_manual`: 3 historical invoices totaling INR 691.00 billed / INR 691.00 paid).

## 2. Database Backup & Migration Summary
- **Pre-Migration Backup:** `backups/pre_phase16_hms_cmd_manual.sql` (68 KB, `0600` permissions).
- **Migration Applied:** `src/main/resources/db/migrations/V16_1__financial_approvals_refunds_credit_notes.sql`
  - `discount_policies` (seeded with `DEFAULT_CONSERVATIVE`: `max_auto_percent = 5.00%`, `max_approval_percent = 20.00%`, `max_fixed_amount = 5000.00`, `allow_waiver = TRUE`).
  - `financial_approval_requests` (supports `DISCOUNT`, `REFUND`, `INVOICE_CANCELLATION`, `INVOICE_WAIVER`, `FINANCIAL_ADJUSTMENT`, with `version`, `expires_at`, `target_snapshot_amount`, and status lifecycle `PENDING`, `APPROVED`, `REJECTED`, `EXECUTED`, `EXPIRED`).
  - `refunds` (`refund_no`, `invoice_id`, `payment_id`, `approval_request_id`, `refund_amount`, `refund_mode`, `verification_status`, `shift_id`).
  - `credit_notes` (`credit_note_no`, `invoice_id`, `approval_request_id`, `amount`, `reason`, `status`).
  - `invoices` extended with `credit_note_amount`, `cancelled_at`, `cancelled_by`, `cancellation_reason`.
  - `cashier_shifts` extended with `cash_refunds`, `total_refunds`.
  - `careplus_app` granted `SELECT, INSERT, UPDATE` on all new tables and `USAGE, SELECT` on all new sequences (no `DELETE` or `TRUNCATE`).

## 3. Domain Models & Status Lifecycle
- `InvoiceStatus`: Added `DRAFT` and `CANCELLED`.
- `Invoice`: Added `creditNoteAmount`, `cancelledAt`, `cancelledBy`, `cancellationReason`; `getBalanceDue()` returns `BigDecimal.ZERO` for `CANCELLED`/`DRAFT` and subtracts `creditNoteAmount` alongside `waivedAmount` and `paidAmount`.
- `CashierShift`: Added `cashRefunds` and `totalRefunds`.
- `ApprovalRequestType`: `DISCOUNT`, `REFUND`, `INVOICE_CANCELLATION`, `INVOICE_WAIVER`, `FINANCIAL_ADJUSTMENT`.
- `ApprovalStatus`: `PENDING`, `APPROVED`, `REJECTED`, `EXECUTED`, `EXPIRED`.
- `DiscountPolicy`, `FinancialApprovalRequest`, `RefundRecord`, `CreditNote`, and `FinancialReportSummary` (extended with `totalWaived`, `totalCreditNotes`, `cancelledAmount`, `totalRefunds`, `netCollections`, `refundsByMethod`).

## 4. Security, RBAC & Maker-Checker Enforcement
- **New Permissions (`Permission.java`):** `REQUEST_FINANCIAL_ADJUSTMENT`, `APPROVE_FINANCIAL_ADJUSTMENT`, `EXECUTE_FINANCIAL_ADJUSTMENT`, `CONFIGURE_DISCOUNT_POLICY`.
- **Role Policy (`RolePermissionPolicy.java`):**
  - `ADMIN`: All permissions (`EnumSet.allOf(Permission.class)`).
  - `BILLING`: `REQUEST_FINANCIAL_ADJUSTMENT`, `EXECUTE_FINANCIAL_ADJUSTMENT` (cannot approve).
  - `RECEPTION`: `REQUEST_FINANCIAL_ADJUSTMENT` (cannot approve or execute).
  - `DOCTOR`, `NURSE`, `PHARMACIST`, `LAB`: No financial approval permissions.
- **Self-Approval Prevention:** `FinancialApprovalRepository.decideRequest(...)` blocks `requested_by == approver.getUserId()`.
- **Legacy Bypass Closed:** Removed direct `ADMIN` discount/waiver input prompts in `ConsoleMenu.handleBilling(User)`; all discounts and waivers now route through `[22] Refunds, Discounts & Approvals`.

## 5. Discount Policy Engine
- `FinancialApprovalService.requestPercentageDiscount` and `requestFixedDiscount` validate positive amounts, mandatory reason (3–255 chars), active invoice status (blocks `CANCELLED`/`DRAFT`), remaining balance bounds, and `DEFAULT_CONSERVATIVE` policy ceilings.

## 6. Refund Workflow & Concurrency Safety
- `FinancialApprovalRepository.executeApprovedRequest` locks the `financial_approval_requests` row (`FOR UPDATE`), checks `status == APPROVED`, checks `expires_at`, locks the target `payments` row (`FOR UPDATE`), sums existing refunds on that payment, and rejects over-refunds atomically.
- Refunds do **not** delete or mutate historical `payments` rows; they insert an immutable `refunds` ledger record.

## 7. Invoice Cancellation Safeguards
- Unpaid invoices (`paid_amount == 0`) can be cancelled via approved `INVOICE_CANCELLATION` request, transitioning `invoices.status` to `CANCELLED` with `cancelled_at`, `cancelled_by`, and `cancellation_reason`.
- Invoices with recorded payments (`paid_amount > 0`) are blocked from cancellation until refunded.
- Cancelled invoices are excluded from `InvoiceRepository.outstanding(...)`, `findOutstandingAll(...)`, and active billed/outstanding totals in `generateFinancialReport(...)`.

## 8. Credit Notes & Financial Adjustments
- Approved `FINANCIAL_ADJUSTMENT` requests atomically insert a `CreditNote` (`CN-...`) and increment `invoices.credit_note_amount`, reducing `balanceDue` without altering historical payment receipts.

## 9. Cashier Shift Refund Reconciliation
- `CashierShiftRepository.closeShift` computes `expectedCash = openingCash + cashCollected - cashRefunds`, ensuring only physical `CASH` refunds reduce expected drawer cash while `UPI`/`CARD` refunds are tracked in `total_refunds` and `summarizeShiftRefunds(int shiftId)`.

## 10. Financial Reporting Enhancements
- `InvoiceRepository.generateFinancialReport` reports:
  - `grossBilled`, `totalDiscounts`, `totalWaived`, `totalCreditNotes`, `cancelledAmount`, `netBilled`
  - `totalCollected`, `totalRefunds`, `netCollections = totalCollected - totalRefunds`
  - `totalOutstanding`, `collectionsByMethod`, `refundsByMethod`, `collectionsByCategory`, `collectionsByDepartment`.

## 11. PDF Receipt & Credit Note Generation
- `PdfReceiptGenerator.generateRefundReceiptPdf(RefundRecord, Invoice, Patient)` writes `receipts/<refundNo>.pdf` with `0600` (`rw-------`) POSIX permissions.
- `PdfReceiptGenerator.generateCreditNotePdf(CreditNote, Invoice, Patient)` writes `receipts/<creditNoteNo>.pdf` with `0600` (`rw-------`) POSIX permissions.
- `PdfReceiptGenerator.generateInvoicePdf` displays `[CANCELLED]` banner + reason and omits UPI payment QR codes on `CANCELLED` or `DRAFT` invoices.

## 12. Audit Logging (`AuditAction.java`)
- Added 14 Phase 16 audit actions (`DISCOUNT_REQUESTED` through `FINANCIAL_ADJUSTMENT_EXECUTED`), recorded atomically via `AuditRepository.insert(conn, ...)` inside the database transaction.

## 13. Command-Line UI Integration (`ConsoleMenu.java`)
- Added `MenuAction.FINANCIAL_APPROVALS(22, "Refunds, Discounts & Approvals", Permission.REQUEST_FINANCIAL_ADJUSTMENT)`.
- Implemented `handleFinancialApprovalsMenu(User)` with 13 options covering discount requests, refund requests, invoice cancellations, credit notes, request viewing, approval/rejection, execution, PDF reprinting, and discount policy configuration.

## 14. Modified & Created Files
- **Migrations:** `src/main/resources/db/migrations/V16_1__financial_approvals_refunds_credit_notes.sql`
- **Models:** `ApprovalRequestType.java`, `ApprovalStatus.java`, `DiscountPolicy.java`, `FinancialApprovalRequest.java`, `RefundRecord.java`, `CreditNote.java`, `InvoiceStatus.java`, `Invoice.java`, `CashierShift.java`, `AuditAction.java`, `FinancialReportSummary.java`
- **Security:** `Permission.java`, `RolePermissionPolicy.java`, `MenuAction.java`
- **Repositories & Services:** `FinancialApprovalRepository.java`, `FinancialApprovalService.java`, `InvoiceRepository.java`, `CashierShiftRepository.java`
- **UI & Utilities:** `ConsoleMenu.java`, `PdfReceiptGenerator.java`
- **Tests:** `RolePermissionPolicyTest.java`, `Phase16FinancialApprovalsTest.java`

## 15. Backups Created
- Database backup: `backups/pre_phase16_hms_cmd_manual.sql`
- Source `.before-phase16` backups created for all modified existing Java files (`InvoiceStatus.java`, `Invoice.java`, `CashierShift.java`, `AuditAction.java`, `Permission.java`, `RolePermissionPolicy.java`, `MenuAction.java`, `InvoiceRepository.java`, `CashierShiftRepository.java`, `PdfReceiptGenerator.java`, `ConsoleMenu.java`).

## 16. Automated Verification Results
- **Offline Unit & Security Suite (`HMS_RUN_DB_TESTS=false mvn clean test`):**
  - `Tests run: 143, Failures: 0, Errors: 0, Skipped: 6` (`CarePlusConcurrencyIntegrationTest` skipped when `HMS_RUN_DB_TESTS=false`) — `BUILD SUCCESS`.
  - Includes 8 new tests in `Phase16FinancialApprovalsTest` and 21 tests in `RolePermissionPolicyTest`.
- **Isolated PostgreSQL Integration Suite (`hms_cmd_test` as `careplus_app`):**
  - `CarePlusConcurrencyIntegrationTest`: `Tests run: 6, Failures: 0, Errors: 0, Skipped: 0` — `BUILD SUCCESS`.
  - Temporary `hms_cmd_test` dropped after verification; `hms_cmd_manual` verified intact (`inv_cnt = 3, billed = 691.00, paid = 691.00`).

## 17. Known Limitations & Scope Boundaries
- Phase 16 covers financial approvals, discounts, waivers, refunds, unpaid invoice cancellations, and credit notes.
- Full pharmacy stock return / inventory restocking on refund remains scoped for Phase 17.
- Advanced IPD bed/ward/discharge workflows remain scoped for Phase 18.

## 18. Least-Privilege & Security Posture
- `careplus_app` has zero `DELETE` or `TRUNCATE` privileges on `financial_approval_requests`, `refunds`, `credit_notes`, `invoices`, `payments`, or `audit_logs`.
- All SQL queries use `PreparedStatement` parameterized bindings.

## 19. Operational Runbook Notes
- Start application with `./start.sh` and select `[22] Refunds, Discounts & Approvals` for all post-billing adjustments.
- Review `logs/` and `receipts/` permissions (`0600` files, `0700` directory).

## 20. Sign-Off
Phase 16 is complete, compiled on Java 17, verified against PostgreSQL 16 (`hms_cmd_manual` migrated, `hms_cmd_test` verified & dropped), and ready for Phase 17.
