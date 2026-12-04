# CarePlus HMS (`CarePlus-CMD-v1.1`) — Phase 18 Completion Report: Advanced IPD, Ward, Room, Bed, Admission & Discharge Management

**Status:** Completed & Verified  
**Date:** 2026-12-04  
**Project Root:** `/Users/sahil/Desktop/CarePlus-CMD-v1.1`  
**Active Development Database:** `hms_cmd_manual` (PostgreSQL 16, restricted account `careplus_app`)

---

## 1. Existing IPD Architecture Inspection
- Prior to Phase 18, `beds` stored flat bed rows (`bed_id`, `branch_id`, `ward_name`, `bed_number`, `daily_rate`, `status`) with no `wards` or `rooms` hierarchy, no reservations, and no cleaning/maintenance separation.
- `ipd_admissions` supported only `ADMITTED` and `DISCHARGED` with no transfer history, no inpatient charge ledger, no advance deposit tracking, and no separation between clinical discharge authorization and administrative discharge.

## 2. Initial Bed and Admission Reconciliation
- Verified `hms_cmd_manual` prior to migration:
  - 4 existing beds: `1 (General Ward / GEN-01 / 1200.00 / AVAILABLE)`, `2 (General Ward / GEN-02 / 1200.00 / AVAILABLE)`, `3 (Semi-Private / SP-01 / 2500.00 / AVAILABLE)`, `4 (ICU / ICU-01 / 5500.00 / AVAILABLE)`.
  - 1 historical admission (`admission_id = 1`, `DISCHARGED`).
  - Financial baseline preserved: `3` invoices, `INR 691.00` billed, `INR 691.00` collected; legacy medicines stock `120, 58, 8`.

## 3. Identified Weaknesses
- No configurable Branch -> Ward -> Room -> Bed hierarchy or bed reservation expiry handling.
- No mid-stay transfer workflow preserving occupancy segments and rate snapshots.
- No inpatient charge posting, idempotency protection, or advance payment allocation.
- Clinical discharge authorization was not separated from administrative/billing discharge.

## 4. Features Implemented
- Configurable `wards`, `rooms`, and `beds` hierarchy with operational statuses (`AVAILABLE`, `RESERVED`, `OCCUPIED`, `CLEANING`, `MAINTENANCE`, `OUT_OF_SERVICE`) and mandatory cleaning confirmation before returning discharged/transferred beds to `AVAILABLE`.
- Timed `bed_reservations` with automatic expiry release (`releaseExpiredReservations`).
- Advanced patient admissions (`PLANNED`, `EMERGENCY`, `OBSERVATION`, `INTERNAL_TRANSFER`) with emergency-care exception support, atomic bed locking, and rate snapshots.
- Safe inpatient transfers (`ipd_bed_occupancy_history`) locking source and destination beds in deterministic order.
- Inpatient charge posting (`ipd_charges`) with idempotency keys and Phase 17 FEFO pharmacy batch deduction.
- Inpatient advance payments (`ipd_advances`), admission financial summaries, controlled 4-stage discharge lifecycle (`ADMITTED -> DISCHARGE_REQUESTED -> DISCHARGE_AUTHORIZED -> DISCHARGED`), `0600` administrative discharge PDFs (`ipd_discharge_documents`), operational dashboards, and occupancy/ALOS analytics.

## 5. Files Created and Modified
- **Migration:** `src/main/resources/db/migrations/V18_1__ward_room_bed_ipd_management.sql`
- **Models:** `Bed.java`, `IpdAdmission.java`, `Ward.java`, `Room.java`, `BedStatus.java`, `AdmissionStatus.java`, `AdmissionType.java`, `BedReservation.java`, `BedOccupancyRecord.java`, `IpdCharge.java`, `IpdAdvance.java`, `IpdFinancialSummary.java`, `IpdDashboardSummary.java`, `IpdAnalyticsReport.java`, `AuditAction.java`
- **Security:** `Permission.java`, `RolePermissionPolicy.java`, `MenuAction.java`
- **Repositories & Services:** `WardRoomBedRepository.java`, `WardRoomBedService.java`, `IpdRepository.java`, `IpdService.java`, `InvoiceRepository.java`, `CashierShiftRepository.java`
- **UI & PDF:** `ConsoleMenu.java`, `PdfReceiptGenerator.java`
- **Tests:** `RolePermissionPolicyTest.java`, `Phase18IpdTest.java`, `Phase18IpdIntegrationTest.java`

## 6. Database Migrations
- Verified pre-migration backup saved at `backups/pre_phase18_hms_cmd_manual.sql` (`0600`, 145 KB).
- `V18_1__ward_room_bed_ipd_management.sql` applied cleanly to `hms_cmd_manual`, seeding 3 wards and 3 rooms from existing `beds`, preserving all `bed_id`s (`1..4`) and `admission_id = 1`, backfilling `ipd_bed_occupancy_history`, updating partial unique indexes `uq_bed_active_adm` and `uq_patient_active_adm` to cover `ADMITTED`, `DISCHARGE_REQUESTED`, and `DISCHARGE_AUTHORIZED`, and granting `SELECT, INSERT, UPDATE` (no `DELETE`/`TRUNCATE`) + sequence `USAGE, SELECT` to `careplus_app`.

## 7. Ward, Room and Bed Architecture
- Hierarchy: `branches -> wards -> rooms -> beds`.
- `WardRoomBedService` enforces `MANAGE_WARDS_ROOMS_BEDS`, blocks deactivating `OCCUPIED` beds, blocks manual status changes on `OCCUPIED` beds, and requires explicit cleaning confirmation to transition `CLEANING -> AVAILABLE`.

## 8. Bed Availability Workflow
- `reserveBed` locks `beds FOR UPDATE`, ensures `AVAILABLE` and `is_active = TRUE`, and creates an `ACTIVE` `bed_reservations` row (`uq_active_bed_reservation`).
- `releaseExpiredReservationsInternal` runs automatically before reservation and admission checks.

## 9. Patient Admission Workflow
- `IpdRepository.admitPatientAdvanced` validates patient (`is_active` unless `emergencyExceptionFlag` is set), validates active doctor, checks no duplicate active admission exists, locks the target bed (accepting `AVAILABLE` or matching `RESERVED`), marks bed `OCCUPIED`, creates `ipd_admissions`, opens `ipd_bed_occupancy_history`, and logs `PATIENT_ADMITTED` atomically.

## 10. Patient Transfer Workflow
- `IpdRepository.transferPatient` locks old and destination beds in ascending `bed_id` order (`FOR UPDATE`), closes the old `ipd_bed_occupancy_history` segment, opens a new segment with the destination bed's `daily_rate`, transitions the old bed to `CLEANING` (if `cleaning_required`) and destination bed to `OCCUPIED`, updates `ipd_admissions`, and logs `PATIENT_TRANSFERRED` atomically.

## 11. Accommodation Charging Policy
- **Policy:** Elapsed 24-hour periods rounded up (`ceil`, minimum 1 day) per occupancy segment in `ipd_bed_occupancy_history`, multiplied by each segment's `daily_rate_snapshot`.

## 12. Inpatient Service Charges
- `ipd_charges` records category, catalog/medicine reference, quantity, unit price snapshot, `line_total`, and unique `(admission_id, idempotency_key)`.
- `PHARMACY` IPD charges deduct from Phase 17 FEFO `medicine_batches` atomically and are billed as `OTHER_SERVICE` on finalization so stock is never double-deducted.

## 13. Advance Payment Workflow
- `collectAdvance` records `ipd_advances` (`COLLECTED`) with `RCPT-ADV-...` and open cashier shift ID without counting deposits as billed revenue until allocated.

## 14. Final Billing Reconciliation
- `finalizeIpdBilling` locks `ipd_admissions`, `ipd_charges`, and `COLLECTED` `ipd_advances` (`FOR UPDATE`), generates one `Invoice` for accommodation segments + unbilled `ipd_charges`, marks advances `ALLOCATED` (`allocated_invoice_id`) so they cannot be allocated twice, and stores `final_invoice_id`.

## 15. Clinical and Administrative Discharge Separation
- `requestDischarge` (`ADMITTED -> DISCHARGE_REQUESTED`).
- `authorizeClinicalDischarge` requires `AUTHORIZE_CLINICAL_DISCHARGE` (`DOCTOR` / `ADMIN` only; `BILLING` and `RECEPTION` are blocked).
- `completeAdminDischarge` requires `DISCHARGE_AUTHORIZED`, allows discharge even with an outstanding balance, prevents duplicate discharge, and releases the bed to `CLEANING` (or `AVAILABLE`).

## 16. Administrative Discharge Documentation
- `PdfReceiptGenerator.generateDischargeDocumentPdf` generates `receipts/DIS-*.pdf` (`0600` permissions) explicitly labeled as an **Administrative IPD Discharge Document** (not a clinical medical discharge summary).

## 17. IPD Analytics Formulas
- **Bed Occupancy Rate (%):** `(occupiedBeds / operationalBeds) * 100`, where `operationalBeds` excludes `MAINTENANCE` and `OUT_OF_SERVICE` beds (returns `0` when `operationalBeds == 0`).
- **Average Length of Stay (ALOS):** `AVG(GREATEST(EXTRACT(EPOCH FROM (discharged_at - admitted_at)) / 86400.0, 1.0))` for `DISCHARGED` admissions.
- **Bed Turnover Rate:** `dischargesCount / operationalBeds` (`0` when `operationalBeds == 0`).

## 18. Permission Matrix
- `ADMIN`: All permissions (`EnumSet.allOf`).
- `DOCTOR`: `VIEW_INPATIENT`, `AUTHORIZE_CLINICAL_DISCHARGE`, `IPD_ADMISSION`.
- `RECEPTION`: `VIEW_INPATIENT`, `RESERVE_BED`, `IPD_ADMISSION`, `TRANSFER_PATIENT`, `COLLECT_IPD_ADVANCE`, `PROCESS_ADMIN_DISCHARGE`, `IPD_DISCHARGE`.
- `BILLING`: `VIEW_INPATIENT`, `POST_IPD_CHARGES`, `COLLECT_IPD_ADVANCE`, `VIEW_IPD_FINANCIALS`, `PROCESS_ADMIN_DISCHARGE`, `IPD_DISCHARGE`, `VIEW_IPD_REPORTS`.
- `PHARMACIST`: `VIEW_INPATIENT`, `POST_IPD_CHARGES`.
- (`NURSE` / `WARD_MANAGER` roles remain deferred until full staff-role provisioning is expanded; permission boundaries are enforced in `IpdService` and `WardRoomBedService`.)

## 19. Audit Protections
- 19 Phase 18 `AuditAction` events recorded atomically inside database transactions via `AuditRepository.insert(conn, ...)`.

## 20. Exact Automated Test Commands and Results
- **Offline Unit & Security Suite (`HMS_RUN_DB_TESTS=false mvn clean test`):**
  - `Tests run: 164, Failures: 0, Errors: 0, Skipped: 17` (`CarePlusConcurrencyIntegrationTest`, `Phase17PharmacyIntegrationTest`, and `Phase18IpdIntegrationTest` skipped when `HMS_RUN_DB_TESTS=false`) — **BUILD SUCCESS** (147 offline tests passed).

## 21. Dedicated Database Integration Test Results
- Executed on fresh `hms_cmd_test` (restored from `backups/pre_phase18_hms_cmd_manual.sql` + `V18_1__...sql`) under `careplus_app`:
  - `CarePlusConcurrencyIntegrationTest`: **Tests run: 6, Failures: 0, Errors: 0, Skipped: 0**
  - `Phase17PharmacyIntegrationTest`: **Tests run: 6, Failures: 0, Errors: 0, Skipped: 0**
  - `Phase18IpdIntegrationTest`: **Tests run: 5, Failures: 0, Errors: 0, Skipped: 0** (covering ward/room/bed creation, reservation expiry, concurrent bed admission conflict, transfer + occupancy history + occupied bed deactivation block, IPD pharmacy FEFO charge + idempotency + advance reconciliation, clinical vs. admin discharge separation, discharge with outstanding balance, cleaning requirement, and dashboard/analytics).
  - Combined: **Tests run: 17, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS**.
  - Temporary `hms_cmd_test` dropped; `hms_cmd_manual` verified intact (`inv_cnt = 3, billed = 691.00, paid = 691.00, bed_cnt = 4`, `medicines` stock `120, 58, 8`).

## 22. Remaining Limitations
- Full clinical medical discharge summaries, clinical notes, and nursing medication administration records belong to Phase 19.

## 23. Manual Verification Checklist
1. Launch `./start.sh`, open `[24] IPD, Ward & Bed Management`.
2. Inspect `[1] View Hospital Bed Availability`, reserve a bed (`[5]`), admit a patient (`[6]`), transfer (`[10]`), post charge (`[11]`), collect advance (`[12]`), view summary (`[13]`), request & authorize discharge (`[14]`, `[15]`), finalize billing (`[16]`), complete discharge (`[17]`), and print PDF (`[18]`).

## 24. Rollback Instructions
- Restore `hms_cmd_manual` from `backups/pre_phase18_hms_cmd_manual.sql` and restore `.before-phase18` source backups if needed.
