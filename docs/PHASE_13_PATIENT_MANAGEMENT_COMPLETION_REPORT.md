# Phase 13 — Patient Management Completion Report

**Project:** CarePlus HMS (`CarePlus-CMD-v1.1`)  
**Target Environment:** Core Java 17, Maven, PostgreSQL 16, JDBC + HikariCP, BCrypt, macOS CLI  
**Database:** `hms_cmd_manual` (application role: `careplus_app`)  
**Date:** 2026-12-03

---

## 1. Existing Implementation Inspection

- **Model & Schema:** `Patient` and `public.patients` previously stored `patient_id`, `branch_id`, `uhid`, `abha_id`, `full_name`, `phone`, `age`, `gender`, `blood_group`, `allergies`, `referral_source`, `address`, and `created_at`.
- **Gaps Identified:** No date of birth, alternate phone, email, structured address (`city`, `state`, `pin_code`), emergency contact details, registration/update employee attribution, active/inactive status, optimistic locking for concurrent edits, patient profile/history aggregation, or dedicated Patient Management submenu.
- **Preserved Relationships:** `appointments.patient_id`, `invoices.patient_id`, and `ipd_admissions.patient_id` foreign keys and existing UHIDs (`HMS-YYYY-NNNN`) were preserved intact.

## 2. Phase 12 Testing Gap Resolution

- **Integration Test Isolation (`CarePlusConcurrencyIntegrationTest` & `DatabaseConfig`):**
  - Removed hardcoded `hms_cmd_integration` URL.
  - Added explicit `HMS_TEST_DB_URL` requirement when `HMS_RUN_DB_TESTS=true`, rejecting `hms_cmd_manual`, `hms_business_dev`, `postgres`, `template0`, and `template1`.
  - Separated fixture `TRUNCATE` administration (`HMS_TEST_ADMIN_USER` / `HMS_TEST_ADMIN_PASSWORD`) from the restricted `careplus_app` connection pool (`DatabaseConfig.switchDatabase(testUrl, appUser, appPass)`), preserving `careplus_app` without `TRUNCATE` privileges.
- **Dedicated `session_version`:** Replaced `updated_at`-based session invalidation with `users.session_version` (incremented only on password change, password reset, role change, deactivation, or reactivation), so normal concurrent `recordLastLogin` updates do not invalidate legitimate sessions.
- **Transactional Audit Helper:** Added `AuditRepository.insert(Connection, ...)` overload for same-transaction audit recording.
- **SLF4J Provider:** Verified `slf4j-api:2.0.16` + `slf4j-simple:2.0.16` are active with zero SLF4J warnings.
- **Outcome:** All **6/6** `CarePlusConcurrencyIntegrationTest` tests passed against isolated `hms_cmd_test` under `careplus_app`.

## 3. Features Implemented

- **Milestone C — Advanced Patient Registration:** Extended `Patient`, `PatientRepository`, `PatientService`, and `ConsoleMenu` with optional `dateOfBirth` (with DOB/age consistency check), `altPhone`, `email`, `city`, `state`, `pinCode`, `emergencyContactName`, `emergencyContactPhone`, `emergencyContactRelation`, `registeredBy`, `isActive`, `updatedAt`, and `updatedBy`. ABHA remains optional (no Aadhaar collection, no false ABDM verification claims).
- **Milestone D — Deterministic Duplicate Detection:** `PatientRepository.findPotentialDuplicates(...)` checks ABHA (hard block on duplicate ABHA), primary mobile (allows shared family mobile numbers with staff review), and normalized name + DOB. Duplicate overrides are logged via `AuditAction.PATIENT_DUPLICATE_OVERRIDE`.
- **Milestone E — Advanced Search:** `PatientRepository.searchPaged(...)` supports numeric `patient_id`, `UHID`, `ABHA`, primary/alternate mobile, and partial case-insensitive `full_name` with parameterized queries and pagination (`LIMIT`/`OFFSET`, max 50 per page).
- **Milestone F — Patient Updates:** `PatientService.updatePatient(...)` + `PatientRepository.updatePatient(...)` enforce `Permission.UPDATE_PATIENT`, preserve immutable `uhid`, validate all demographic fields, use optimistic locking (`updated_at`), record `updated_by`, and log `AuditAction.PATIENT_UPDATED`.
- **Milestone G — Patient Profile & Visit History:** Added `PatientHistorySummary` and `PatientService.getPatientHistory(...)` aggregating demographics, OPD appointments, IPD admissions, and invoices/balances with role-based visibility (`BILLING` hides clinical allergies/OPD/IPD; `DOCTOR` hides financial invoices/balances).
- **Milestone H — Patient Account Status:** `PatientService.setPatientActiveStatus(...)` enforces `Permission.MANAGE_PATIENT_STATUS` (`ADMIN` only), prevents deactivation during active IPD admissions or unpaid invoice balances, never deletes historical records, and logs `PATIENT_ACTIVATED` / `PATIENT_DEACTIVATED`.
- **Milestone I — CMD Submenu & RBAC:** Added `UPDATE_PATIENT`, `VIEW_PATIENT_PROFILE`, `VIEW_PATIENT_HISTORY`, and `MANAGE_PATIENT_STATUS` permissions, plus `[18] Patient Management (Profile, Update, History & Status)` opening the 7-option submenu while keeping established `[1]`–`[17]` options intact.

## 4. Database Migrations

- **Pre-migration Backup:** `backups/pre_phase13_hms_cmd_manual.sql` (44 KB, `0600` permissions).
- **Applied Migration:** `src/main/resources/db/migrations/V13_1__session_version_and_patient_management.sql` applied to `hms_cmd_manual` as `postgres` (authorized by user).
  - Added `users.session_version` (`INTEGER NOT NULL DEFAULT 1`).
  - Added 13 non-destructive `patients` columns, `chk_patients_pin_code` / `chk_patients_email` constraints, and 4 indexes (`idx_patients_branch_phone`, `idx_patients_branch_name_lower`, `idx_patients_branch_abha`, `idx_patients_branch_active`).

## 5. Files Created and Modified

- **Created:**
  - `src/main/resources/db/migrations/V13_1__session_version_and_patient_management.sql`
  - `src/main/java/com/hms/model/PatientHistorySummary.java`
  - `src/test/java/com/hms/service/PatientManagementTest.java`
  - `docs/PHASE_13_PATIENT_MANAGEMENT_COMPLETION_REPORT.md`
- **Modified (with `.before-phase13` / `.before-phase12` backups):**
  - `src/main/java/com/hms/config/DatabaseConfig.java`
  - `src/main/java/com/hms/model/User.java`, `src/main/java/com/hms/model/Patient.java`, `src/main/java/com/hms/model/AuditAction.java`
  - `src/main/java/com/hms/repository/UserRepository.java`, `src/main/java/com/hms/repository/StaffRepository.java`, `src/main/java/com/hms/repository/AuditRepository.java`, `src/main/java/com/hms/repository/PatientRepository.java`
  - `src/main/java/com/hms/security/Permission.java`, `src/main/java/com/hms/security/RolePermissionPolicy.java`, `src/main/java/com/hms/security/MenuAction.java`
  - `src/main/java/com/hms/service/AuthService.java`, `src/main/java/com/hms/service/PatientService.java`
  - `src/main/java/com/hms/ui/ConsoleMenu.java`
  - `src/test/java/com/hms/integration/CarePlusConcurrencyIntegrationTest.java`, `src/test/java/com/hms/security/AuthSecurityTest.java`, `src/test/java/com/hms/security/RolePermissionPolicyTest.java`, `src/test/java/com/hms/service/PatientServiceTest.java`

## 6. Security & Privacy Protections

- Service-layer `authService.requirePermission(...)` checks on registration, search, profile, update, history, and status changes.
- Role-based filtering in `ConsoleMenu` so `BILLING` does not see clinical allergies/OPD/IPD details and `DOCTOR` does not see financial invoice details.
- Audit logs record `patientId` and `uhid` only — no phone numbers, emails, ABHA IDs, passwords, or clinical notes are written to `security_audit_logs`.
- All queries use JDBC `PreparedStatement` with `careplus_app` (no `DELETE`/`TRUNCATE` on `patients`).

## 7. Patient Management Workflow & Updated CMD Menu

- Main menu retains `[1]`–`[17]` unchanged and adds `[18] Patient Management (Profile, Update, History & Status)` for `ADMIN`, `RECEPTION`, `DOCTOR`, and `BILLING`.
- Submenu `[18]` provides: `1. Register New Patient`, `2. Search Patients`, `3. View Patient Profile`, `4. Update Patient Information`, `5. View Patient Visit History`, `6. Review Potential Duplicate Patients`, `7. Change Patient Record Status`, `0. Back to Main Menu`.

## 8. Actual Test Results

- **Offline Regression & Unit Suite (`HMS_RUN_DB_TESTS=false mvn clean test`):**
  - **Total:** 127 | **Passed:** 121 | **Failures:** 0 | **Errors:** 0 | **Skipped:** 6 (`CarePlusConcurrencyIntegrationTest`) | **Result:** `BUILD SUCCESS`
- **Isolated DB Integration Suite (`HMS_TEST_DB_URL=jdbc:postgresql://localhost:5432/hms_cmd_test HMS_DB_USERNAME=careplus_app ... mvn test -Dtest=CarePlusConcurrencyIntegrationTest`):**
  - **Total:** 6 | **Passed:** 6 | **Failures:** 0 | **Errors:** 0 | **Skipped:** 0 | **Result:** `BUILD SUCCESS`

## 9. Manual Verification Requirements

1. Run `./start.sh`, log in as `reception`, open `[18] Patient Management`, register a synthetic patient with DOB and emergency contact, verify age calculation and UHID assignment.
2. Register a family member sharing the same mobile number to verify the duplicate warning and override flow.
3. Search with pagination, update residential city/PIN, and inspect `[17] View Security Audit Logs` as `admin` for `PATIENT_REGISTERED` / `PATIENT_UPDATED` / `PATIENT_DUPLICATE_OVERRIDE`.
4. Attempt patient deactivation as `reception` (denied) and as `admin` (allowed when no active IPD/unpaid balance exists).

## 10. Remaining Limitations

- Pharmacy purchase line-item breakdown is not separately itemized in `PatientHistorySummary` (invoices show total/paid/outstanding amounts).
- Automated `PatientManagementTest` uses an in-memory `PatientRepository` stub; live SQL queries for `updatePatient` and `getPatientHistory` should be exercised via manual testing in `./start.sh`.

## 11. Rollback Instructions

1. Restore `.before-phase13` backups of modified Java files if reverting Phase 13.
2. If needed, restore `hms_cmd_manual` from `backups/pre_phase13_hms_cmd_manual.sql` (only on explicit authorization).
3. Re-run `HMS_RUN_DB_TESTS=false mvn clean test`.
