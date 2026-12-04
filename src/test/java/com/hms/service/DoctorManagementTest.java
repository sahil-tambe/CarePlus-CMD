package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.*;
import com.hms.security.LoginAttemptService;
import org.junit.jupiter.api.Test;
import org.mindrot.jbcrypt.BCrypt;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class DoctorManagementTest {

    private static class MemoryAuditRepo extends AuditRepository {
        final List<AuditLog> logs = new ArrayList<>();

        @Override
        public void insert(Integer branchId, Integer actorUserId, String actorUsername, String action,
                           String targetType, String targetId, AuditOutcome outcome, String details) {
            logs.add(new AuditLog(logs.size() + 1L, branchId, actorUserId, actorUsername,
                    action, targetType, targetId, outcome, details, OffsetDateTime.now(ZoneOffset.UTC)));
        }

        @Override
        public void insert(Connection conn, Integer branchId, Integer actorUserId, String actorUsername, String action,
                           String targetType, String targetId, AuditOutcome outcome, String details) {
            insert(branchId, actorUserId, actorUsername, action, targetType, targetId, outcome, details);
        }
    }

    private static class StubUserRepo extends UserRepository {
        final User user;

        StubUserRepo(Role role, int userId) {
            user = new User();
            user.setUserId(userId);
            user.setBranchId(1);
            user.setUsername(role.name().toLowerCase(Locale.ROOT));
            user.setPasswordHash(BCrypt.hashpw("StrongPass!2026", BCrypt.gensalt(4)));
            user.setFullName("Test " + role.name());
            user.setRole(role);
            user.setActive(true);
            user.setMustChangePassword(false);
            user.setSessionVersion(1);
        }

        @Override
        public Optional<User> findActiveByUsername(String username) {
            return Optional.of(user);
        }

        @Override
        public boolean recordLastLogin(int branchId, int userId, String expectedPasswordHash) {
            return true;
        }
    }

    private static class InMemoryDepartmentRepo extends DepartmentRepository {
        final Map<Integer, Department> store = new LinkedHashMap<>();
        int nextId = 1;
        boolean hasDoctors = false;

        @Override
        public List<Department> findAll(int branchId, boolean activeOnly) {
            return store.values().stream()
                    .filter(d -> !activeOnly || d.isActive())
                    .toList();
        }

        @Override
        public Optional<Department> findById(int branchId, int departmentId) {
            return Optional.ofNullable(store.get(departmentId));
        }

        @Override
        public boolean existsCodeOrName(int branchId, String code, String name, Integer excludeId) {
            return store.values().stream().anyMatch(d ->
                    (excludeId == null || d.getDepartmentId() != excludeId)
                            && (d.getCode().equalsIgnoreCase(code) || d.getName().equalsIgnoreCase(name)));
        }

        @Override
        public boolean hasActiveDoctors(int branchId, int departmentId) {
            return hasDoctors;
        }

        @Override
        public Department create(Department dept, User admin, AuditRepository auditRepo) {
            dept.setDepartmentId(nextId++);
            store.put(dept.getDepartmentId(), dept);
            if (admin != null && auditRepo != null) {
                auditRepo.insert(1, admin.getUserId(), admin.getUsername(),
                        AuditAction.DEPARTMENT_CREATED.name(), "DEPARTMENT",
                        String.valueOf(dept.getDepartmentId()), AuditOutcome.SUCCESS, null);
            }
            return dept;
        }

        @Override
        public boolean updateStatus(int branchId, int departmentId, boolean active, User admin, AuditRepository auditRepo) {
            Department d = store.get(departmentId);
            if (d == null) return false;
            d.setActive(active);
            return true;
        }
    }

    private static class InMemoryDoctorRepo extends DoctorRepository {
        final Map<Integer, Doctor> store = new LinkedHashMap<>();
        int nextDocId = 1;
        int nextUserId = 100;

        @Override
        public List<Doctor> findAllActive(int branchId) {
            return store.values().stream().filter(Doctor::isActive).toList();
        }

        @Override
        public List<Doctor> findAll(int branchId) {
            return new ArrayList<>(store.values());
        }

        @Override
        public Optional<Doctor> findById(int doctorId) {
            return Optional.ofNullable(store.get(doctorId));
        }

        @Override
        public Optional<Doctor> findByUserId(int branchId, int userId) {
            return store.values().stream().filter(d -> Objects.equals(d.getUserId(), userId)).findFirst();
        }

        @Override
        public boolean existsMedicalRegistration(int branchId, String council, String regNo, Integer excludeDoctorId) {
            return store.values().stream().anyMatch(d ->
                    (excludeDoctorId == null || d.getDoctorId() != excludeDoctorId)
                            && council.equalsIgnoreCase(d.getRegistrationCouncil())
                            && regNo.equalsIgnoreCase(d.getRegistrationNo()));
        }

        @Override
        public Doctor registerDoctorAtomically(
                int branchId, String username, String passwordHash, Doctor doctor, User admin, AuditRepository auditRepo) {
            doctor.setDoctorId(nextDocId++);
            doctor.setUserId(nextUserId++);
            doctor.setUpdatedAt(OffsetDateTime.now(ZoneOffset.UTC));
            store.put(doctor.getDoctorId(), doctor);
            if (admin != null && auditRepo != null) {
                auditRepo.insert(1, admin.getUserId(), admin.getUsername(),
                        AuditAction.DOCTOR_REGISTERED.name(), "DOCTOR",
                        String.valueOf(doctor.getDoctorId()), AuditOutcome.SUCCESS, null);
            }
            return doctor;
        }

        @Override
        public boolean updateProfile(Doctor doctor, OffsetDateTime expectedUpdatedAt, User admin, AuditRepository auditRepo) {
            Doctor existing = store.get(doctor.getDoctorId());
            if (existing == null || (expectedUpdatedAt != null && !expectedUpdatedAt.equals(existing.getUpdatedAt()))) {
                return false;
            }
            doctor.setUpdatedAt(existing.getUpdatedAt().plusSeconds(1));
            store.put(doctor.getDoctorId(), doctor);
            return true;
        }

        @Override
        public boolean updateFees(int branchId, int doctorId, BigDecimal newVisitFee, BigDecimal followupFee,
                                  User admin, AuditRepository auditRepo) {
            Doctor d = store.get(doctorId);
            if (d == null) return false;
            d.setNewVisitFee(newVisitFee);
            d.setFollowupFee(followupFee);
            if (admin != null && auditRepo != null) {
                auditRepo.insert(1, admin.getUserId(), admin.getUsername(),
                        AuditAction.DOCTOR_FEE_UPDATED.name(), "DOCTOR",
                        String.valueOf(doctorId), AuditOutcome.SUCCESS, null);
            }
            return true;
        }

        @Override
        public boolean setDoctorActiveStatus(int branchId, int doctorId, boolean active, User admin, AuditRepository auditRepo) {
            Doctor d = store.get(doctorId);
            if (d == null) return false;
            d.setActive(active);
            return true;
        }
    }

    private static class InMemoryStaffRepo extends StaffRepository {
        @Override
        public boolean usernameExists(String username) {
            return false;
        }
    }

    private static class InMemoryScheduleRepo extends DoctorScheduleRepository {
        final List<DoctorSchedule> schedules = new ArrayList<>();
        final List<DoctorLeave> leaves = new ArrayList<>();
        final List<LocalTime> bookedSlots = new ArrayList<>();
        int nextScheduleId = 1;
        int nextLeaveId = 1;

        @Override
        public List<DoctorSchedule> findSchedulesByDoctor(int branchId, int doctorId, boolean activeOnly) {
            return schedules.stream()
                    .filter(s -> s.getDoctorId() == doctorId && (!activeOnly || s.isActive()))
                    .toList();
        }

        @Override
        public List<DoctorSchedule> findActiveSchedulesForDate(int branchId, int doctorId, LocalDate date) {
            return schedules.stream()
                    .filter(s -> s.getDoctorId() == doctorId && s.isActive() && s.getDayOfWeek() == date.getDayOfWeek())
                    .toList();
        }

        @Override
        public DoctorSchedule saveSchedule(DoctorSchedule schedule, User admin, AuditRepository auditRepo) {
            schedule.setScheduleId(nextScheduleId++);
            schedules.add(schedule);
            if (admin != null && auditRepo != null) {
                auditRepo.insert(1, admin.getUserId(), admin.getUsername(),
                        AuditAction.DOCTOR_SCHEDULE_SAVED.name(), "DOCTOR",
                        String.valueOf(schedule.getDoctorId()), AuditOutcome.SUCCESS, null);
            }
            return schedule;
        }

        @Override
        public List<DoctorLeave> findActiveLeavesForDate(int branchId, int doctorId, LocalDate date) {
            return leaves.stream()
                    .filter(l -> l.getDoctorId() == doctorId && "ACTIVE".equals(l.getStatus())
                            && !date.isBefore(l.getLeaveStartDate()) && !date.isAfter(l.getLeaveEndDate()))
                    .toList();
        }

        @Override
        public DoctorLeave saveLeave(DoctorLeave leave, User admin, AuditRepository auditRepo) {
            leave.setLeaveId(nextLeaveId++);
            leaves.add(leave);
            if (admin != null && auditRepo != null) {
                auditRepo.insert(1, admin.getUserId(), admin.getUsername(),
                        AuditAction.DOCTOR_LEAVE_UPDATED.name(), "DOCTOR",
                        String.valueOf(leave.getDoctorId()), AuditOutcome.SUCCESS, null);
            }
            return leave;
        }

        @Override
        public int countBookedAppointmentsForDate(int branchId, int doctorId, LocalDate date) {
            return bookedSlots.size();
        }

        @Override
        public List<LocalTime> findBookedSlotsForDate(int branchId, int doctorId, LocalDate date) {
            return bookedSlots;
        }
    }

    private static class InMemoryAppointmentRepo extends AppointmentRepository {
        final List<Appointment> appts = new ArrayList<>();
        int nextId = 1;

        @Override
        public Appointment save(Appointment appt) {
            appt.setAppointmentId(nextId++);
            appt.setTokenNo(appts.size() + 1);
            appts.add(appt);
            return appt;
        }

        @Override
        public List<Appointment> findByDateAndDoctor(int branchId, int doctorId, LocalDate date) {
            return appts.stream()
                    .filter(a -> a.getDoctorId() == doctorId && a.getAppointmentDate().equals(date))
                    .toList();
        }
    }

    private AuthService loggedInAs(Role role, int userId, MemoryAuditRepo auditRepo) {
        AuthService auth = new AuthService(
                new StubUserRepo(role, userId),
                new LoginAttemptService(),
                new AuditService(auditRepo));
        auth.login(role.name().toLowerCase(Locale.ROOT), "StrongPass!2026");
        return auth;
    }

    @Test
    void departmentCreationPreventsDuplicatesAndBlocksUnsafeDeactivation() {
        MemoryAuditRepo audit = new MemoryAuditRepo();
        AuthService admin = loggedInAs(Role.ADMIN, 1, audit);
        InMemoryDepartmentRepo repo = new InMemoryDepartmentRepo();
        DepartmentService service = new DepartmentService(repo, admin, audit);

        Department card = service.createDepartment("CARD", "Cardiology", "Heart care");
        assertEquals("CARD", card.getCode());
        assertThrows(ValidationException.class, () -> service.createDepartment("CARD", "Other", null));
        assertThrows(ValidationException.class, () -> service.createDepartment("CAR2", "Cardiology", null));

        repo.hasDoctors = true;
        assertThrows(ValidationException.class, () -> service.setDepartmentActiveStatus(card.getDepartmentId(), false));
        repo.hasDoctors = false;
        service.setDepartmentActiveStatus(card.getDepartmentId(), false);
        assertFalse(repo.store.get(card.getDepartmentId()).isActive());

        // Reception cannot create departments
        AuthService reception = loggedInAs(Role.RECEPTION, 2, audit);
        DepartmentService receptionService = new DepartmentService(repo, reception, audit);
        assertThrows(ValidationException.class, () -> receptionService.createDepartment("ENT", "ENT", null));
    }

    @Test
    void doctorRegistrationEnforcesUniqueMedicalRegAndSupportsFeeAndStatusUpdates() {
        MemoryAuditRepo audit = new MemoryAuditRepo();
        AuthService admin = loggedInAs(Role.ADMIN, 1, audit);
        InMemoryDepartmentRepo deptRepo = new InMemoryDepartmentRepo();
        Department gen = deptRepo.create(new Department() {{ setCode("GEN"); setName("General Medicine"); }}, admin.getCurrentUser(), audit);
        InMemoryDoctorRepo docRepo = new InMemoryDoctorRepo();
        DoctorService service = new DoctorService(docRepo, deptRepo, new InMemoryStaffRepo(), admin, audit);

        Doctor doc = new Doctor();
        doc.setFullName("Dr. Kavita Rao");
        doc.setDepartmentId(gen.getDepartmentId());
        doc.setSpecialization("Internal Medicine");
        doc.setRegistrationNo("MMC-2026-101");
        doc.setRegistrationCouncil("Maharashtra Medical Council");
        doc.setNewVisitFee(new BigDecimal("600.00"));
        doc.setFollowupFee(new BigDecimal("350.00"));

        Doctor saved = service.registerDoctor("drkavita", "TempPass!2026", "TempPass!2026", doc);
        assertNotNull(saved.getUserId());

        // Duplicate medical registration rejected
        Doctor dup = new Doctor();
        dup.setFullName("Dr. Duplicate");
        dup.setSpecialization("Medicine");
        dup.setRegistrationNo("MMC-2026-101");
        dup.setRegistrationCouncil("Maharashtra Medical Council");
        dup.setNewVisitFee(new BigDecimal("500.00"));
        dup.setFollowupFee(new BigDecimal("300.00"));
        assertThrows(ValidationException.class,
                () -> service.registerDoctor("drdup", "TempPass!2026", "TempPass!2026", dup));

        // Optimistic lock check on profile update
        OffsetDateTime stale = saved.getUpdatedAt();
        saved.setRoomNo("OPD-5");
        service.updateDoctorProfile(saved, stale);
        assertThrows(ValidationException.class, () -> service.updateDoctorProfile(saved, stale));

        service.updateConsultationFee(saved.getDoctorId(), new BigDecimal("750.00"), new BigDecimal("400.00"));
        assertEquals(new BigDecimal("750.00"), docRepo.findById(saved.getDoctorId()).orElseThrow().getNewVisitFee());
    }

    @Test
    void schedulesPreventOverlapsRespectLeavesCapacityAndPreserveHistoricalFees() {
        MemoryAuditRepo audit = new MemoryAuditRepo();
        AuthService admin = loggedInAs(Role.ADMIN, 1, audit);
        InMemoryDoctorRepo docRepo = new InMemoryDoctorRepo();
        Doctor doc = new Doctor();
        doc.setDoctorId(1);
        doc.setUserId(3);
        doc.setFullName("Dr. Arjun Sharma");
        doc.setNewVisitFee(new BigDecimal("500.00"));
        doc.setFollowupFee(new BigDecimal("300.00"));
        doc.setActive(true);
        docRepo.store.put(1, doc);

        InMemoryScheduleRepo schedRepo = new InMemoryScheduleRepo();
        InMemoryAppointmentRepo apptRepo = new InMemoryAppointmentRepo();
        DoctorScheduleService schedService = new DoctorScheduleService(
                schedRepo, docRepo, apptRepo, admin, audit);

        LocalDate monday = LocalDate.now().plusDays(1);
        while (monday.getDayOfWeek() != DayOfWeek.MONDAY) {
            monday = monday.plusDays(1);
        }
        final LocalDate nextMonday = monday;

        DoctorSchedule morning = new DoctorSchedule();
        morning.setDoctorId(1);
        morning.setDayOfWeek(DayOfWeek.MONDAY);
        morning.setStartTime(LocalTime.of(9, 0));
        morning.setEndTime(LocalTime.of(12, 0));
        morning.setSlotDurationMinutes(30);
        morning.setMaxAppointments(2);
        schedService.createSchedule(morning);

        // Overlapping Monday session rejected
        DoctorSchedule overlap = new DoctorSchedule();
        overlap.setDoctorId(1);
        overlap.setDayOfWeek(DayOfWeek.MONDAY);
        overlap.setStartTime(LocalTime.of(11, 0));
        overlap.setEndTime(LocalTime.of(13, 0));
        overlap.setSlotDurationMinutes(30);
        overlap.setMaxAppointments(4);
        assertThrows(ValidationException.class, () -> schedService.createSchedule(overlap));

        // Non-overlapping evening session allowed
        DoctorSchedule evening = new DoctorSchedule();
        evening.setDoctorId(1);
        evening.setDayOfWeek(DayOfWeek.MONDAY);
        evening.setStartTime(LocalTime.of(16, 0));
        evening.setEndTime(LocalTime.of(18, 0));
        evening.setSlotDurationMinutes(30);
        evening.setMaxAppointments(4);
        schedService.createSchedule(evening);

        AppointmentService apptService = new AppointmentService(apptRepo, docRepo, schedService);
        Appointment booked = apptService.bookAppointment(
                1, 1, 1, nextMonday, LocalTime.of(9, 30), VisitType.NEW, "Fever");
        assertEquals(new BigDecimal("500.00"), booked.getConsultationFee());

        // Fee change does not alter historical appointment snapshot
        doc.setNewVisitFee(new BigDecimal("800.00"));
        assertEquals(new BigDecimal("500.00"), booked.getConsultationFee());

        // Full-day leave blocks availability
        DoctorLeave leave = new DoctorLeave();
        leave.setDoctorId(1);
        leave.setLeaveStartDate(nextMonday);
        leave.setLeaveEndDate(nextMonday);
        leave.setFullDay(true);
        schedService.addLeave(leave);
        assertTrue(schedService.getAvailableSlots(1, 1, nextMonday).isEmpty());
        assertThrows(ValidationException.class, () -> apptService.bookAppointment(
                1, 2, 1, nextMonday, LocalTime.of(16, 30), VisitType.NEW, "Checkup"));

        // Doctor ownership restriction: doctor userId=3 cannot view doctorId=2's appointments
        AuthService doctorAuth = loggedInAs(Role.DOCTOR, 3, audit);
        DoctorScheduleService doctorDashService = new DoctorScheduleService(
                schedRepo, docRepo, apptRepo, doctorAuth, audit);
        assertEquals(1, doctorDashService.getDoctorAppointments(1, 1, nextMonday).size());
        assertThrows(ValidationException.class, () -> doctorDashService.getDoctorAppointments(1, 2, nextMonday));
    }
}
