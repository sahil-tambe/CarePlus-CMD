# Phase 14 — Doctor, Department, and Availability Management Completion Report

**Project:** CarePlus HMS (`CarePlus-CMD-v1.1`)  
**Target Environment:** Core Java 17, Maven, PostgreSQL 16, JDBC + HikariCP, BCrypt, macOS CLI  
**Database:** `hms_cmd_manual` (application role: `careplus_app`)  
**Date:** 2026-12-04

---

## 1. Initial Source and Database Inspection

- Inspected `Doctor`, `DoctorRepository`, `AppointmentRepository`, `AppointmentService`, `ConsoleMenu`, `RolePermissionPolicy`, and `public.doctors` / `public.appointments` in `hms_cmd_manual`.
- **Pre-Phase-14 Baseline:** 2 seeded doctors (`Dr. Arjun Sharma` linked to `user_id=3`, `Dr. Neha Kulkarni` unlinked), no `departments`, `doctor_schedules`, or `doctor_leaves` tables, and `Appointment` did not snapshot consultation fees at booking time.
- Verified offline baseline: 127 tests total (121 passing, 6 skipped).

## 2. Existing Functionality Verified

- Existing `appointments` (`uq_doctor_daily_token`, `uq_doctor_slot`, `pg_advisory_xact_lock`), `ipd_admissions`, `invoices`, `patients`, and `users` relationships preserved intact.
- `CarePlusConcurrencyIntegrationTest` updated to enforce **positive test database identity verification** (`hms_cmd_test*`, `hms_test_*`, or `hms_cmd_integration`) in addition to protecting `hms_cmd_manual` and `hms_business_dev`.
- Transactional `AuditRepository.insert(Connection, ...)` overload wired into all Phase 14 department, doctor, schedule, and leave mutations.

## 3. New Features Implemented

- **Department Management (Milestone B):** `Department` model, `DepartmentRepository`, and `DepartmentService` supporting create, view, search, update, activate, and deactivate with unique code/name checks and active-doctor dependency protection.
- **Atomic Doctor Registration & Profile Management (Milestones C & D):** `DoctorService` + `DoctorRepository.registerDoctorAtomically(...)` atomically create the `DOCTOR` user account (with `must_change_password = TRUE` and BCrypt `gensalt(12)`), linked `doctors` profile, and `DOCTOR_REGISTERED` audit log in one transaction. Supports medical registration uniqueness `(council, registration_no)`, `BigDecimal` fee validation, optimistic-locking profile updates, and synchronized doctor + user activation/deactivation (with `session_version` bump).
- **Doctor Scheduling & Leave Management (Milestones E & F):** `DoctorSchedule`, `DoctorLeave`, `DoctorScheduleRepository`, and `DoctorScheduleService` supporting multiple weekly sessions per day, break periods, effective date ranges, overlap prevention, `Asia/Kolkata` timezone default, full-day and partial-day leaves, leave cancellation, and affected-appointment lookup.
- **Appointment Integration (Milestone G):** `AppointmentService` and `AppointmentRepository.save(...)` validate doctor availability/leaves/schedule windows, enforce daily schedule capacity atomically inside `pg_advisory_xact_lock`, and snapshot `consultation_fee` onto `appointments` so historical records retain original prices.
- **Doctor Dashboard & Admin CMD Interface (Milestones H & I):**
  - `[19] Doctor & Department Management` (`Permission.MANAGE_DOCTORS`) for `ADMIN`.
  - `[20] My Doctor Dashboard` (`Permission.VIEW_DOCTOR_DASHBOARD`) for `DOCTOR`, scoped strictly to the logged-in doctor's own profile, appointments, and weekly schedule.

## 4. Files Created and Modified

- **Created:**
  - `src/main/resources/db/migrations/V14_1__departments_doctors_scheduling.sql`
  - `src/main/java/com/hms/model/Department.java`, `DoctorSchedule.java`, `DoctorLeave.java`
  - `src/main/java/com/hms/repository/DepartmentRepository.java`, `DoctorScheduleRepository.java`
  - `src/main/java/com/hms/service/DepartmentService.java`, `DoctorService.java`, `DoctorScheduleService.java`
  - `src/test/java/com/hms/service/DoctorManagementTest.java`
  - `docs/PHASE_14_DOCTOR_MANAGEMENT_COMPLETION_REPORT.md`
- **Modified (with `.before-phase14` backups):**
  - `src/main/java/com/hms/model/Doctor.java`, `Appointment.java`, `AuditAction.java`
  - `src/main/java/com/hms/repository/DoctorRepository.java`, `AppointmentRepository.java`
  - `src/main/java/com/hms/security/Permission.java`, `RolePermissionPolicy.java`, `MenuAction.java`
  - `src/main/java/com/hms/service/AppointmentService.java`
  - `src/main/java/com/hms/ui/ConsoleMenu.java`
  - `src/test/java/com/hms/integration/CarePlusConcurrencyIntegrationTest.java`, `src/test/java/com/hms/security/RolePermissionPolicyTest.java`

## 5. Database Schema Migrations

- **Pre-migration Backup:** `backups/pre_phase14_hms_cmd_manual.sql` (47 KB, `0600` permissions).
- **Applied Migration (`V14_1__departments_doctors_scheduling.sql`):**
  - Created `departments` (seeded `GEN` General Medicine and `PED` Pediatrics, linked existing doctors).
  - Extended `doctors` with `department_id`, `registration_no`, `registration_council`, `experience_years`, `contact_phone`, `email`, `employment_type`, `available_for_appointments`, `updated_at`, and `uq_doctors_reg_no`.
  - Created `doctor_schedules` and `doctor_leaves` with time/break/date check constraints.
  - Added `appointments.consultation_fee` (`NUMERIC(10,2)`).
  - Granted `SELECT, INSERT, UPDATE` on new tables and `USAGE, SELECT` on new sequences to `careplus_app`.

## 6. Doctor Registration Workflow

Admin selects `[19] -> 2. Register New Doctor`, enters login username, temporary password (masked via `stty -echo`), full name, optional department, specialization, qualification, medical registration no/council, experience, contact, email, `BigDecimal` fees, room, and employment type. `DoctorRepository.registerDoctorAtomically(...)` inserts `users` (`DOCTOR`, `must_change_password=TRUE`), `doctors`, and `DOCTOR_REGISTERED` audit log in a single transaction.

## 7. Department Management Workflow

Admin selects `[19] -> 1. Manage Departments` to view, search, create, update, activate, or deactivate departments. Duplicate codes/names are rejected, and deactivation is blocked if active doctors remain assigned.

## 8. Scheduling and Availability Workflow

Admin configures weekly sessions (`[19] -> 7`) with day-of-week, start/end times, duration, capacity, breaks, and effective dates (overlaps rejected). Leaves (`[19] -> 8`) support full-day and partial-day unavailability, alerting on affected appointments without silently cancelling them.

## 9. Appointment Integration

`[3] Book OPD Appointment` allows optional department filtering, displays available slots from `DoctorScheduleService.getAvailableSlots(...)`, validates leaves/sessions/capacity inside `AppointmentRepository.save(...)`'s advisory lock, and snapshots `consultation_fee`.

## 10. Permission Matrix

| Permission / Option | ADMIN | RECEPTION | DOCTOR | PHARMACIST | BILLING |
| --- | :---: | :---: | :---: | :---: | :---: |
| `MANAGE_DEPARTMENTS` / `MANAGE_DOCTORS` (`[19]`) | ✅ | ❌ | ❌ | ❌ | ❌ |
| `VIEW_DOCTOR_AVAILABILITY` | ✅ | ✅ | ✅ | ❌ | ❌ |
| `VIEW_DOCTOR_DASHBOARD` (`[20]`) | ✅ | ❌ | ✅ | ❌ | ❌ |

## 11. Security and Privacy Protections

- All department, doctor, schedule, leave, and dashboard methods enforce `Permission` checks at the service layer.
- Doctors viewing `[20]` are restricted to their own `doctor_id` (enforced against `user.getUserId()`).
- Leave records do not store sensitive medical/personal leave reasons.
- Sensitive mutations and their `AuditAction` entries execute atomically inside the same JDBC transaction via `AuditRepository.insert(conn, ...)`.

## 12. Actual Automated Test Results

- **Offline Regression & Unit Suite (`HMS_RUN_DB_TESTS=false mvn clean test`):**
  - **Total:** 130 | **Passed:** 124 | **Failures:** 0 | **Errors:** 0 | **Skipped:** 6 (`CarePlusConcurrencyIntegrationTest`) | **Result:** `BUILD SUCCESS`

## 13. Database Integration Results

- **Isolated DB Suite (`HMS_TEST_DB_URL=jdbc:postgresql://localhost:5432/hms_cmd_test HMS_DB_USERNAME=careplus_app ... mvn test -Dtest=CarePlusConcurrencyIntegrationTest`):**
  - **Total:** 6 | **Passed:** 6 | **Failures:** 0 | **Errors:** 0 | **Skipped:** 0 | **Result:** `BUILD SUCCESS` (temporary `hms_cmd_test` dropped after verification).

## 14. Remaining Limitations

- `DoctorManagementTest` exercises service/business logic with in-memory repository stubs; live SQL paths for schedules/leaves/department CRUD should be exercised manually via `./start.sh`.
- Doctor-linked user creation requires `must_change_password = TRUE` on first login before the doctor can access `[20] My Doctor Dashboard`.

## 15. Manual Verification Checklist

1. Run `./start.sh`, log in as `admin`, open `[19] Doctor & Department Management`, create a department (e.g., `CARD` Cardiology), and register a test doctor.
2. Configure Monday morning + evening sessions for the doctor and verify `[3] Book OPD Appointment` shows available slots and department filter.
3. Add a full-day leave and verify booking on that date is blocked with an affected-appointment warning if bookings exist.
4. Log in as `drsharma` (`DOCTOR`), change password if prompted, and verify `[20] My Doctor Dashboard` displays only `Dr. Arjun Sharma`'s appointments and schedule.

## 16. Rollback Instructions

1. Restore `.before-phase14` backups of modified files if reverting Phase 14.
2. If needed, restore `hms_cmd_manual` from `backups/pre_phase14_hms_cmd_manual.sql` (only on explicit authorization).
3. Re-run `HMS_RUN_DB_TESTS=false mvn clean test`.
