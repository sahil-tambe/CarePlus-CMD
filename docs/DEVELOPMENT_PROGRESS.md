# CarePlus HMS (`CarePlus-CMD-v1.1`) — Development Progress

**Last Updated:** 2026-12-03  
**Current Phase:** Phase 13 — Patient Management (**Completed**)

---

## Completed Milestones

- **Phases 1–11 (Core Hospital Operations):** Patient registration & search, OPD appointments & queue, billing & payment recording, PDF receipts & UPI QR, pharmacy inventory & billing, IPD admission/discharge, hospital analytics, CSV export, and scheduled database backups.
- **Phase 12 — Security and Authentication (Completed & Verified):**
  - Centralized RBAC, hidden terminal password input, password complexity & self-service change, persistent PostgreSQL `login_attempts` lockout, staff management, `users.session_version` revocation, least-privilege `careplus_app`, security audit logging + `[17] View Security Audit Logs`, and **6/6** isolated `CarePlusConcurrencyIntegrationTest` passing.
- **Phase 13 — Patient Management (Completed & Verified):**
  - Extended `patients` schema (`V13_1__session_version_and_patient_management.sql`), `Patient` model, and `PatientHistorySummary`.
  - Deterministic duplicate detection (ABHA, mobile, name+DOB) with shared-family-mobile support and override auditing.
  - Paginated multi-field search (`ID`, `UHID`, `ABHA`, `phone`, partial `full_name`).
  - Optimistic-locking patient updates (immutable `uhid`), role-filtered patient profile & visit history, and guarded patient activation/deactivation.
  - `[18] Patient Management` CMD submenu with centralized RBAC.
  - **121/121** offline unit/security tests passing + **6/6** isolated DB concurrency integration tests passing.

---

## Pending Milestones

- **Phase 14 — Clinical & Pharmacy Workflow Enhancements / Packaging:**
  - Align `start.sh` preflight `psql` check with `careplus_app`.
  - Revoke `UPDATE` on legacy `audit_logs` from `careplus_app`.
  - Executable distribution packaging and deployment guide.

---

## Known Technical Debt

- Audit log inserts in `AuthService`, `StaffManagementService`, and `PatientService` execute on a separate connection outside the business mutation transaction (though `AuditRepository.insert(Connection, ...)` is now available).
- Local `.before-*` and `.bak` backup files exist in the working tree for rollback safety and can be cleaned up after sign-off.
