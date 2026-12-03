# Phase 12 — Security and Authentication Completion Report

**Project:** CarePlus HMS (`CarePlus-CMD-v1.1`)  
**Target Environment:** Core Java 17, Maven, PostgreSQL 16, JDBC + HikariCP, BCrypt, macOS CLI  
**Database:** `hms_cmd_manual` (application role: `careplus_app`)  
**Date:** 2026-12-03

---

## 1. Initial Project Inspection

- **Source & Test Inventory:** Inspected `pom.xml`, `start.sh`, `DatabaseConfig.java`, `AutomationScheduler.java`, `ConsoleMenu.java`, `AuthService.java`, `AuditService.java`, `StaffManagementService.java`, `LoginAttemptService.java`, repositories, models, and `src/test/java`.
- **Pre-Phase-12-Completion Baseline:**
  - `HMS_RUN_DB_TESTS=false mvn test`: **114 total tests** — **108 passed, 0 failures, 0 errors, 6 skipped** (`CarePlusConcurrencyIntegrationTest`).
  - `hms_cmd_manual` contained 13 tables owned by `postgres`, with `careplus_app` configured as non-superuser (`rolsuper=f`, `rolcreaterole=f`, `rolcreatedb=f`, `rolbypassrls=f`).

## 2. Existing Features Verified

- Centralized RBAC (`Permission`, `RolePermissionPolicy`, `MenuAction`) with dynamic role-specific menus for `ADMIN`, `RECEPTION`, `DOCTOR`, `PHARMACIST`, and `BILLING`.
- Hidden terminal password input (`stty -echo < /dev/tty` with `finally` echo restoration).
- Password complexity policy (`PasswordPolicy`: min 12 chars, max 72 UTF-8 bytes, confirmation match, common-password rejection) and self-service password change (`[15] Change My Password`).
- Staff management (`[16] Manage Staff`) with transactional role/status updates, self-deactivation prevention, last-active-admin protection, and doctor profile protection.
- Compulsory temporary password change enforcement (`must_change_password`).
- Security audit table (`security_audit_logs`), `AuditService`, `AuditRepository`, and `[17] View Security Audit Logs` for `ADMIN`.

## 3. Security Vulnerabilities & Gaps Discovered

1. **Unconnected / Unverified Database Backup Audit Logging (Milestone B):** `AutomationScheduler.runDatabaseBackup()` returned `void`, swallowed `IOException`, did not verify non-empty output file size or restrict file permissions (`0600`), and `ConsoleMenu.handlePharmacyAlertsAndBackup()` did not call `auditDatabaseBackup(...)` or distinguish success from failure.
2. **Incomplete Denied-Access Audit Context (Milestone C):** `AuthService.requirePermission(...)` logged `ACCESS_DENIED` without recording which `Permission` was attempted, and `AuthService.requireRole(...)` did not log `ACCESS_DENIED` at all.
3. **In-Memory-Only Failed Login Protection (Milestone D):** `LoginAttemptService` stored attempt state in a process-local `HashMap`, resetting lockouts on application restart and failing to share lockout state across concurrent instances.
4. **Session Reactivation After Deactivation + Reactivation (Milestone E):** `AuthService.validateActiveSession()` checked `userId`, `branchId`, `role`, `mustChangePassword`, and `passwordHash`, but did not check `updated_at`. If an admin deactivated and then reactivated an account before the user's next action, the user's pre-deactivation session could become valid again.
5. **Build & Logging Configuration Warnings (Milestone G):** `pom.xml` used `<source>17</source><target>17</target>` (triggering `--release 17` system module warnings) and mismatched `slf4j-api:1.7.36` (transitive from HikariCP 5.1.0) against `slf4j-simple:2.0.16` (causing SLF4J `StaticLoggerBinder` fallback to NOP).
6. **Startup & Integration Test Gaps Observed:**
   - `start.sh` exports `HMS_DB_USERNAME="careplus_app"` but runs its `psql` preflight check as `-U postgres`.
   - `CarePlusConcurrencyIntegrationTest` hardcodes `hms_cmd_integration`, uses `db.username=hms_app` from `application.properties`, and executes `TRUNCATE TABLE ... CASCADE` (which `careplus_app` is rightly denied).

## 4. Changes Implemented

- **Milestone B (Database Backup Audit & Hardening):**
  - Updated `AutomationScheduler.runDatabaseBackup()` to return `boolean`, validate JDBC URL/username configuration, verify `Files.isRegularFile(backupFile) && Files.size(backupFile) > 0`, delete failed/empty files, and apply POSIX `0700` on `backups/` and `0600` (`rw-------`) on generated `.sql` files.
  - Connected `ConsoleMenu.handlePharmacyAlertsAndBackup()` to `auditDatabaseBackup(user, AuditOutcome.SUCCESS / FAILURE)` and accurate success/error console messages.
- **Milestone C (Audit Logging Enhancements):**
  - Added `AuditService.record(..., String details)` overload (sanitizing `details` to 500 chars).
  - Updated `AuthService.requirePermission(...)` and `requireRole(...)` to log `ACCESS_DENIED` with attempted `permission=...` / `requiredRoles=...` / `reason=PASSWORD_CHANGE_REQUIRED` in `details` (no passwords or secrets).
  - Updated `ConsoleMenu.handleViewAuditLogs()` to display `Details` when present.
- **Milestone D (Persistent Failed Login Protection):**
  - Created versioned non-destructive SQL migration `src/main/resources/db/migrations/V12_4__persistent_login_attempts.sql` (`login_attempts` table + cleanup index + `GRANT SELECT, INSERT, UPDATE, DELETE` to `careplus_app`) and applied it to `hms_cmd_manual`.
  - Created `LoginAttemptStore` interface and PostgreSQL-backed `LoginAttemptRepository` with transactional `FOR UPDATE` row locking, 5-attempt / 15-minute lockout, automatic expiry pruning, 10,000-row cap eviction to prevent unbounded growth from unknown usernames, and lowercase-trimmed normalization.
  - Updated `LoginAttemptService` to delegate to `LoginAttemptStore` (in-memory for unit tests, `LoginAttemptRepository` for `AuthService`).
- **Milestone E (Session Reactivation Prevention):**
  - Added `updatedAt` (`OffsetDateTime`) to `User`, selected/mapped `updated_at` in `UserRepository`, added `recordLastLoginAndReturnUpdatedAt(...)` (`RETURNING updated_at`), and updated `AuthService.validateActiveSession()` to invalidate sessions whenever `updated_at` changes.
- **Milestone G (Build & Dependency Cleanup):**
  - Updated `pom.xml` to `<maven.compiler.release>17</maven.compiler.release>` / `<release>17</release>` and added explicit `org.slf4j:slf4j-api:2.0.16` to match `slf4j-simple:2.0.16`.

## 5. Files Created

- `src/main/resources/db/migrations/V12_4__persistent_login_attempts.sql`
- `src/main/java/com/hms/security/LoginAttemptStore.java`
- `src/main/java/com/hms/repository/LoginAttemptRepository.java`
- `src/test/java/com/hms/security/AuthSecurityTest.java`
- `src/test/java/com/hms/security/BackupSecurityTest.java`
- `docs/PHASE_12_SECURITY_COMPLETION_REPORT.md`
- `docs/DEVELOPMENT_PROGRESS.md`

## 6. Files Modified

- `pom.xml` (backup: `pom.xml.before-phase12`)
- `src/main/java/com/hms/service/AutomationScheduler.java` (backup: `AutomationScheduler.java.before-phase12`)
- `src/main/java/com/hms/ui/ConsoleMenu.java` (backup: `ConsoleMenu.java.before-phase12`)
- `src/main/java/com/hms/service/AuditService.java` (backup: `AuditService.java.before-phase12`)
- `src/main/java/com/hms/service/AuthService.java` (backup: `AuthService.java.before-phase12`)
- `src/main/java/com/hms/security/LoginAttemptService.java` (backup: `LoginAttemptService.java.before-phase12`)
- `src/main/java/com/hms/model/User.java` (backup: `User.java.before-phase12`)
- `src/main/java/com/hms/repository/UserRepository.java` (backup: `UserRepository.java.before-phase12`)

## 7. Database Migrations

- **Applied Migration:** `src/main/resources/db/migrations/V12_4__persistent_login_attempts.sql` applied to `hms_cmd_manual` as `postgres` (authorized by user).
  - Created `public.login_attempts` (`username_key VARCHAR(100) PRIMARY KEY`, `failed_attempts`, `last_failure_at`, `locked_until`, `updated_at`), index `idx_login_attempts_cleanup`, and granted `SELECT, INSERT, UPDATE, DELETE` to `careplus_app`.

## 8. Exact Tests Executed

1. `HMS_RUN_DB_TESTS=false mvn clean test` (offline unit & security regression suite)
2. `HMS_DB_URL=jdbc:postgresql://localhost:5432/hms_cmd_test HMS_RUN_DB_TESTS=true mvn test -Dtest=CarePlusConcurrencyIntegrationTest` (live DB integration test attempt against isolated `hms_cmd_test`)

## 9. Actual Passing, Failing, and Skipped Test Counts

- **Offline Suite (`HMS_RUN_DB_TESTS=false mvn clean test`):**
  - **Total:** 120
  - **Passed:** 114 (`StaffPermissionTest`: 8, `BackupSecurityTest`: 1, `AuthSecurityTest`: 5, `RolePermissionPolicyTest`: 21, `LoginAttemptServiceTest`: 10, `StaffPolicyTest`: 18, `AuditPermissionTest`: 5, `PasswordPolicyTest`: 10, `PatientServiceTest`: 6, `BillingServiceTest`: 5, `AppointmentServiceTest`: 7, `StaffManagementServiceTest`: 10, `IpdServiceTest`: 8)
  - **Failures:** 0
  - **Errors:** 0
  - **Skipped:** 6 (`CarePlusConcurrencyIntegrationTest`)
  - **Result:** `BUILD SUCCESS`
- **Live DB Integration Suite (`CarePlusConcurrencyIntegrationTest`):**
  - **Resolved in Phase 13 Milestone A:** Removed hardcoded `hms_cmd_integration`, separated `TRUNCATE` fixture setup (`HMS_TEST_ADMIN_USER`) from `careplus_app`, added protection against `hms_cmd_manual` / `hms_business_dev`, and replaced `updated_at` session tracking with `users.session_version`.
  - **Verified on isolated `hms_cmd_test`:** **6/6 tests passed, 0 failures, 0 errors, 0 skipped** (`BUILD SUCCESS`).

## 10. Database Permission Verification

Verified against `hms_cmd_manual` as `postgres`:
- `careplus_app` role flags: `rolsuper = f`, `rolcreaterole = f`, `rolcreatedb = f`, `rolbypassrls = f`.
- Schema/DB privileges: `has_schema_privilege('careplus_app', 'public', 'CREATE') = f`, `has_database_privilege('careplus_app', 'hms_cmd_manual', 'CREATE') = f`.
- `security_audit_logs`: `careplus_app=ar/postgres` (`INSERT`, `SELECT` only — no `UPDATE`, `DELETE`, or `TRUNCATE`).
- `login_attempts`: `SELECT`, `INSERT`, `UPDATE`, `DELETE` granted to `careplus_app`.
- Hospital tables (`patients`, `appointments`, `invoices`, `invoice_items`, `payments`, `ipd_admissions`, `beds`, `doctors`, `medicines`, `branches`, `users`): `SELECT`, `INSERT`, `UPDATE` only (no `DELETE`, `TRUNCATE`, `DROP`).
- Note: Legacy `audit_logs` table currently grants `SELECT, INSERT, UPDATE` to `careplus_app`; `UPDATE` on `audit_logs` can be revoked in a future hardening pass if unused.

## 11. Backup and Restoration Verification

- Verified `pg_dump -U postgres -d hms_cmd_manual -F p` followed by `psql -U postgres -d hms_cmd_test -v ON_ERROR_STOP=1` on an isolated `hms_cmd_test` database.
- Confirmed restored row counts (`users: 6`, `patients: 2`, `security_audit_logs: 2`) and dropped the temporary `hms_cmd_test` database afterward.

## 12. Remaining Security Limitations

1. **Audit Atomicity:** `AuthService` and `StaffManagementService` record `security_audit_logs` in a separate JDBC connection rather than inside the same transaction as `users` mutations; an audit DB failure logs a stderr warning without rolling back the business mutation.
2. **Legacy `audit_logs` `UPDATE` Grant:** `careplus_app` still has `UPDATE` privilege on the older `audit_logs` table (whereas `security_audit_logs` is strictly append-only).
3. **`start.sh` Preflight Check:** `start.sh` checks `psql -U postgres` while exporting `HMS_DB_USERNAME="careplus_app"`.
4. **Concurrency Integration Test Setup:** `CarePlusConcurrencyIntegrationTest` requires an isolated test database (`hms_cmd_integration`) and a role/credentials with `TRUNCATE` privileges, so it remains skipped in offline runs.
5. **Maven Runtime Warnings:** Jansi native-access and Guava `sun.misc.Unsafe` warnings come from Maven 3.x's own runtime jars on JDK 25, not from CarePlus dependencies.

## 13. Manual Verification Steps Requiring User Involvement

1. Start the application with `./start.sh` and log in as `admin`.
2. Test `[11] Run Pharmacy Expiry Check & Database Backup`, verify the new `.sql` file in `backups/` has `0600` permissions, and check `[17] View Security Audit Logs` for `DATABASE_BACKUP` (`SUCCESS`).
3. Test 5 failed logins on a non-admin demo account (e.g., `pharmacy`), restart `./start.sh`, and confirm the account remains locked for 15 minutes (persistent lockout).
4. Test `[16] Manage Staff` deactivation followed by reactivation on a dummy account while logged in as that user in another terminal to verify the old session stays invalidated.

## 14. Rollback Instructions

1. Restore any modified Java/Maven files from their `.before-phase12` backups (e.g., `mv pom.xml.before-phase12 pom.xml`, `mv src/main/java/com/hms/service/AuthService.java.before-phase12 src/main/java/com/hms/service/AuthService.java`, etc.).
2. Remove newly created files (`LoginAttemptStore.java`, `LoginAttemptRepository.java`, `AuthSecurityTest.java`, `BackupSecurityTest.java`, `V12_4__persistent_login_attempts.sql`).
3. If needed, drop the new `login_attempts` table in `hms_cmd_manual` (`DROP TABLE IF EXISTS public.login_attempts;`) — no existing tables or hospital data were altered.
4. Re-run `HMS_RUN_DB_TESTS=false mvn clean test`.

## 15. Recommended Next Development Milestone

**Phase 13 — Production Packaging, Automated Test Isolation & Operational Hardening:**
- Parameterize `CarePlusConcurrencyIntegrationTest` (`HMS_TEST_DB_URL` + dedicated test role) so all 6 DB concurrency tests run cleanly in CI.
- Update `start.sh` preflight check to authenticate as `careplus_app` instead of `postgres`.
- Revoke unused `UPDATE` privilege on legacy `audit_logs` from `careplus_app`.
- Package CarePlus-CMD as an executable shaded/uber JAR with externalized configuration.
