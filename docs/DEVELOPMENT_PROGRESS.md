# CarePlus HMS (`CarePlus-CMD-v1.1`) — Development Progress

**Last Updated:** 2026-12-03  
**Current Phase:** Phase 12 — Security and Authentication (**Completed**)

---

## Completed Milestones

- **Phases 1–11 (Core Hospital Operations):**
  - Patient registration & search, OPD appointments & queue, billing & payment recording, PDF receipts & UPI QR, pharmacy inventory & billing, IPD admission/discharge, hospital analytics, CSV export, and scheduled database backups.
- **Phase 12 — Security and Authentication:**
  - **12.1 Centralized RBAC:** `Permission`, `RolePermissionPolicy`, `MenuAction`, dynamic role-based CLI menus.
  - **12.2 Hidden Password Input:** `stty -echo < /dev/tty` terminal password masking with `finally` echo restoration.
  - **12.3 Password Policy & Change Password:** `PasswordPolicy` (12+ chars, <=72 UTF-8 bytes), BCrypt (`gensalt(12)`), `[15] Change My Password`, compulsory `must_change_password` enforcement.
  - **12.4 Persistent Failed Login Protection:** PostgreSQL-backed `login_attempts` table (`V12_4__persistent_login_attempts.sql`), `LoginAttemptRepository`, 5-attempt / 15-minute lockout shared across restarts and instances, expiry pruning & bounded table growth.
  - **12.5 Staff Management & Session Security:** `[16] Manage Staff`, transactional `StaffRepository.updateAccess(...)` (last-admin & doctor-role protection), `updated_at` session invalidation preventing old sessions from surviving deactivation + reactivation, and `last_login_at` tracking.
  - **12.6 Least-Privilege Database Role:** Verified `careplus_app` is non-superuser with no `CREATE`/`DROP`/`TRUNCATE` and append-only (`SELECT, INSERT`) access on `security_audit_logs`.
  - **12.7 Security Audit Logging & Viewer:** Authentication, staff management, denied-access (`permission=...` details), database backup (`SUCCESS`/`FAILURE` + `0600` file permissions), and `[17] View Security Audit Logs`.
  - **Build & Test Cleanup:** Java `--release 17` compiler config, aligned SLF4J 2.0.16 (`slf4j-api` + `slf4j-simple`), and **114/114 offline unit/security tests passing** (`CarePlusConcurrencyIntegrationTest` 6 tests skipped offline).

---

## Pending Milestones

- **Phase 13 — Operational Hardening & CI Integration:**
  - Parameterize `CarePlusConcurrencyIntegrationTest` for isolated test DB execution without `hms_app` / `TRUNCATE` blockers.
  - Align `start.sh` preflight `psql` check with `careplus_app`.
  - Revoke `UPDATE` on legacy `audit_logs` from `careplus_app`.
  - Executable distribution packaging and deployment documentation.

---

## Known Technical Debt

- Audit log inserts in `AuthService` and `StaffManagementService` execute on a separate connection outside the `users` mutation transaction.
- `CarePlusConcurrencyIntegrationTest` hardcodes `hms_cmd_integration` and relies on `TRUNCATE TABLE ... CASCADE`.
- Local `.before-*` and `.bak` backup files exist in the working tree for rollback safety and should be cleaned up once Phase 12 is signed off.
