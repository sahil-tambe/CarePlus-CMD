package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AuditRepository;
import com.hms.repository.PatientRepository;
import com.hms.repository.UserRepository;
import com.hms.security.LoginAttemptService;
import org.junit.jupiter.api.Test;
import org.mindrot.jbcrypt.BCrypt;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class PatientManagementTest {

    private static class InMemoryPatientRepository extends PatientRepository {
        final Map<Integer, Patient> store = new LinkedHashMap<>();
        int nextId = 1;
        boolean activeAdmission = false;
        boolean unpaidInvoice = false;
        boolean forceOptimisticConflict = false;
        List<Appointment> appointments = new ArrayList<>();
        List<Invoice> invoices = new ArrayList<>();
        List<IpdAdmission> admissions = new ArrayList<>();

        @Override
        public boolean existsDuplicate(String phone, String fullName) {
            return store.values().stream().anyMatch(p ->
                    p.getPhone().equals(phone) && p.getFullName().equalsIgnoreCase(fullName.trim()));
        }

        @Override
        public List<Patient> findPotentialDuplicates(String phone, String fullName, LocalDate dob, String abhaId) {
            List<Patient> matches = new ArrayList<>();
            for (Patient p : store.values()) {
                boolean abhaMatch = abhaId != null && abhaId.equals(p.getAbhaId());
                boolean phoneMatch = phone != null && phone.equals(p.getPhone());
                boolean nameDobMatch = fullName != null && !fullName.isBlank()
                        && p.getFullName().equalsIgnoreCase(fullName.trim())
                        && (dob == null || dob.equals(p.getDateOfBirth()));
                if (abhaMatch || phoneMatch || nameDobMatch) {
                    matches.add(copy(p));
                }
            }
            return matches;
        }

        @Override
        public Patient save(Patient patient) {
            int id = nextId++;
            patient.setPatientId(id);
            patient.setUhid(String.format("HMS-2026-%04d", id));
            LocalDateTime now = LocalDateTime.now();
            patient.setCreatedAt(now);
            patient.setUpdatedAt(now);
            store.put(id, copy(patient));
            return copy(patient);
        }

        @Override
        public Optional<Patient> findById(int patientId) {
            Patient p = store.get(patientId);
            return p == null ? Optional.empty() : Optional.of(copy(p));
        }

        @Override
        public Optional<Patient> findByUhid(String uhid) {
            return store.values().stream()
                    .filter(p -> p.getUhid().equalsIgnoreCase(uhid))
                    .findFirst()
                    .map(this::copy);
        }

        @Override
        public List<Patient> searchPaged(String keyword, boolean includeInactive, int limit, int offset) {
            String kw = keyword.toLowerCase(Locale.ROOT);
            List<Patient> filtered = new ArrayList<>();
            for (Patient p : store.values()) {
                if (!includeInactive && !p.isActive()) continue;
                if (p.getFullName().toLowerCase(Locale.ROOT).contains(kw)
                        || p.getPhone().contains(kw)
                        || p.getUhid().toLowerCase(Locale.ROOT).contains(kw)
                        || String.valueOf(p.getPatientId()).equals(kw)) {
                    filtered.add(copy(p));
                }
            }
            int end = Math.min(filtered.size(), offset + limit);
            return offset >= filtered.size() ? Collections.emptyList() : filtered.subList(offset, end);
        }

        @Override
        public boolean updatePatient(Patient patient, LocalDateTime expectedUpdatedAt) {
            Patient existing = store.get(patient.getPatientId());
            if (existing == null || forceOptimisticConflict) {
                return false;
            }
            if (expectedUpdatedAt != null && !expectedUpdatedAt.equals(existing.getUpdatedAt())) {
                return false;
            }
            patient.setUpdatedAt(existing.getUpdatedAt().plusSeconds(1));
            store.put(patient.getPatientId(), copy(patient));
            return true;
        }

        @Override
        public boolean hasActiveAdmissions(int patientId) {
            return activeAdmission;
        }

        @Override
        public boolean hasUnpaidInvoices(int patientId) {
            return unpaidInvoice;
        }

        @Override
        public boolean updateActiveStatus(int patientId, boolean active, Integer updatedBy) {
            Patient existing = store.get(patientId);
            if (existing == null) return false;
            existing.setActive(active);
            existing.setUpdatedBy(updatedBy);
            existing.setUpdatedAt(existing.getUpdatedAt().plusSeconds(1));
            return true;
        }

        @Override
        public List<Appointment> findAppointmentsByPatient(int patientId, int limit) {
            return appointments;
        }

        @Override
        public List<Invoice> findInvoicesByPatient(int patientId, int limit) {
            return invoices;
        }

        @Override
        public List<IpdAdmission> findIpdAdmissionsByPatient(int patientId, int limit) {
            return admissions;
        }

        private Patient copy(Patient s) {
            Patient c = new Patient();
            c.setPatientId(s.getPatientId());
            c.setUhid(s.getUhid());
            c.setAbhaId(s.getAbhaId());
            c.setFullName(s.getFullName());
            c.setPhone(s.getPhone());
            c.setAltPhone(s.getAltPhone());
            c.setEmail(s.getEmail());
            c.setDateOfBirth(s.getDateOfBirth());
            c.setAge(s.getAge());
            c.setGender(s.getGender());
            c.setBloodGroup(s.getBloodGroup());
            c.setAllergies(s.getAllergies());
            c.setReferralSource(s.getReferralSource());
            c.setAddress(s.getAddress());
            c.setCity(s.getCity());
            c.setState(s.getState());
            c.setPinCode(s.getPinCode());
            c.setEmergencyContactName(s.getEmergencyContactName());
            c.setEmergencyContactPhone(s.getEmergencyContactPhone());
            c.setEmergencyContactRelation(s.getEmergencyContactRelation());
            c.setRegisteredBy(s.getRegisteredBy());
            c.setActive(s.isActive());
            c.setCreatedAt(s.getCreatedAt());
            c.setUpdatedAt(s.getUpdatedAt());
            c.setUpdatedBy(s.getUpdatedBy());
            return c;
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

    private static class MemoryAuditRepo extends AuditRepository {
        final List<AuditLog> logs = new ArrayList<>();

        @Override
        public void insert(Integer branchId, Integer actorUserId, String actorUsername, String action,
                           String targetType, String targetId, AuditOutcome outcome, String details) {
            logs.add(new AuditLog(logs.size() + 1L, branchId, actorUserId, actorUsername,
                    action, targetType, targetId, outcome, details, OffsetDateTime.now(ZoneOffset.UTC)));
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

    private Patient syntheticPatient(String name, String phone) {
        Patient p = new Patient();
        p.setFullName(name);
        p.setPhone(phone);
        p.setDateOfBirth(LocalDate.of(1995, 5, 10));
        p.setGender(Gender.FEMALE);
        p.setBloodGroup("o+");
        p.setCity("Pune");
        p.setState("Maharashtra");
        p.setPinCode("411001");
        p.setEmail("SYNTHETIC.USER@EXAMPLE.COM");
        return p;
    }

    @Test
    void registersExtendedDemographicsAndComputesAgeFromDob() {
        MemoryAuditRepo auditRepo = new MemoryAuditRepo();
        AuthService auth = loggedInAs(Role.RECEPTION, 2, auditRepo);
        InMemoryPatientRepository repo = new InMemoryPatientRepository();
        PatientService service = new PatientService(repo, auth, new AuditService(auditRepo));

        Patient saved = service.registerPatient(syntheticPatient("Asha Synthetic", "9876543210"), false);
        assertEquals("HMS-2026-0001", saved.getUhid());
        assertEquals("O+", saved.getBloodGroup());
        assertEquals("synthetic.user@example.com", saved.getEmail());
        assertTrue(saved.getAge() >= 30);
        assertEquals(2, saved.getRegisteredBy());
        assertTrue(auditRepo.logs.stream().anyMatch(l ->
                AuditAction.PATIENT_REGISTERED.name().equals(l.action())));
    }

    @Test
    void rejectsInvalidDemographicsAndMismatchedDobAge() {
        InMemoryPatientRepository repo = new InMemoryPatientRepository();
        PatientService service = new PatientService(repo);

        Patient futureDob = syntheticPatient("Future Person", "9876543210");
        futureDob.setDateOfBirth(LocalDate.now().plusDays(1));
        assertThrows(ValidationException.class, () -> service.registerPatient(futureDob, false));

        Patient mismatch = syntheticPatient("Mismatch Person", "9876543210");
        mismatch.setAge(10); // DOB 1995 vs age 10
        assertThrows(ValidationException.class, () -> service.registerPatient(mismatch, false));

        Patient badPin = syntheticPatient("Bad Pin", "9876543210");
        badPin.setPinCode("011001");
        assertThrows(ValidationException.class, () -> service.registerPatient(badPin, false));

        Patient sameAlt = syntheticPatient("Same Alt", "9876543210");
        sameAlt.setAltPhone("9876543210");
        assertThrows(ValidationException.class, () -> service.registerPatient(sameAlt, false));
    }

    @Test
    void allowsSharedFamilyMobileAndAuditsDuplicateOverride() {
        MemoryAuditRepo auditRepo = new MemoryAuditRepo();
        AuthService auth = loggedInAs(Role.RECEPTION, 2, auditRepo);
        InMemoryPatientRepository repo = new InMemoryPatientRepository();
        PatientService service = new PatientService(repo, auth, new AuditService(auditRepo));

        service.registerPatient(syntheticPatient("Rohan Family", "9876543211"), false);
        // Different name sharing family mobile is allowed without override
        Patient child = service.registerPatient(syntheticPatient("Ananya Family", "9876543211"), false);
        assertEquals("Ananya Family", child.getFullName());

        // Same name + phone triggers duplicate warning unless override is true
        assertThrows(ValidationException.class,
                () -> service.registerPatient(syntheticPatient("Rohan Family", "9876543211"), false));

        Patient overridden = service.registerPatient(syntheticPatient("Rohan Family", "9876543211"), true);
        assertNotNull(overridden.getUhid());
        assertTrue(auditRepo.logs.stream().anyMatch(l ->
                AuditAction.PATIENT_DUPLICATE_OVERRIDE.name().equals(l.action())));
    }

    @Test
    void updatesPreserveUhidAndDetectConcurrentModification() {
        MemoryAuditRepo auditRepo = new MemoryAuditRepo();
        AuthService auth = loggedInAs(Role.RECEPTION, 2, auditRepo);
        InMemoryPatientRepository repo = new InMemoryPatientRepository();
        PatientService service = new PatientService(repo, auth, new AuditService(auditRepo));

        Patient saved = service.registerPatient(syntheticPatient("Meera Update", "9876543212"), false);
        LocalDateTime originalUpdatedAt = saved.getUpdatedAt();

        saved.setUhid("HACKED-UHID");
        saved.setCity("Mumbai");
        Patient updated = service.updatePatient(saved, originalUpdatedAt);
        assertEquals("HMS-2026-0001", updated.getUhid());
        assertEquals("Mumbai", updated.getCity());

        // Stale timestamp must be rejected
        assertThrows(ValidationException.class, () -> service.updatePatient(updated, originalUpdatedAt));
    }

    @Test
    void enforcesRoleAccessAndBlocksDeactivationWithActiveWorkflows() {
        MemoryAuditRepo auditRepo = new MemoryAuditRepo();
        InMemoryPatientRepository repo = new InMemoryPatientRepository();
        AuthService adminAuth = loggedInAs(Role.ADMIN, 1, auditRepo);
        PatientService adminService = new PatientService(repo, adminAuth, new AuditService(auditRepo));

        Patient saved = adminService.registerPatient(syntheticPatient("Vikram Status", "9876543213"), false);

        // Reception cannot change status
        AuthService receptionAuth = loggedInAs(Role.RECEPTION, 2, auditRepo);
        PatientService receptionService = new PatientService(repo, receptionAuth, new AuditService(auditRepo));
        assertThrows(ValidationException.class,
                () -> receptionService.setPatientActiveStatus(saved.getPatientId(), false));

        // Admin cannot deactivate during active IPD admission or unpaid invoice
        repo.activeAdmission = true;
        assertThrows(ValidationException.class,
                () -> adminService.setPatientActiveStatus(saved.getPatientId(), false));
        repo.activeAdmission = false;

        repo.unpaidInvoice = true;
        assertThrows(ValidationException.class,
                () -> adminService.setPatientActiveStatus(saved.getPatientId(), false));
        repo.unpaidInvoice = false;

        adminService.setPatientActiveStatus(saved.getPatientId(), false);
        assertFalse(adminService.findById(saved.getPatientId()).isActive());
        assertTrue(auditRepo.logs.stream().anyMatch(l ->
                AuditAction.PATIENT_DEACTIVATED.name().equals(l.action())));
    }

    @Test
    void aggregatesHistoryTotalsAndSupportsPagedSearch() {
        MemoryAuditRepo auditRepo = new MemoryAuditRepo();
        AuthService auth = loggedInAs(Role.ADMIN, 1, auditRepo);
        InMemoryPatientRepository repo = new InMemoryPatientRepository();
        PatientService service = new PatientService(repo, auth, new AuditService(auditRepo));

        Patient saved = service.registerPatient(syntheticPatient("Kiran History", "9876543214"), false);
        Invoice inv = new Invoice();
        inv.setInvoiceNo("INV-1");
        inv.setTotalAmount(new BigDecimal("1000.00"));
        inv.setPaidAmount(new BigDecimal("400.00"));
        inv.setStatus(InvoiceStatus.PARTIAL);
        repo.invoices.add(inv);

        PatientHistorySummary summary = service.getPatientHistory(saved.getPatientId());
        assertEquals(new BigDecimal("1000.00"), summary.totalBilled());
        assertEquals(new BigDecimal("400.00"), summary.totalPaid());
        assertEquals(new BigDecimal("600.00"), summary.totalOutstanding());

        assertEquals(1, service.searchPatients("Kiran", 0, 10, true).size());
        assertEquals(0, service.searchPatients("Kiran", 1, 10, true).size());
    }
}
