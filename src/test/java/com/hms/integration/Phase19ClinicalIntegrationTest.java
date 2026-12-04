package com.hms.integration;

import com.hms.config.DatabaseConfig;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.*;
import com.hms.security.LoginAttemptService;
import com.hms.service.*;
import org.junit.jupiter.api.*;
import org.mindrot.jbcrypt.BCrypt;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "HMS_RUN_DB_TESTS", matches = "true")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Phase19ClinicalIntegrationTest {

    private static int doctorId;
    private static int patientId;
    private static int medicineId;
    private static int encounterId;
    private static int signedNoteId;
    private static int prescriptionId;
    private static int rxItemId;

    private static AuthService adminAuth;
    private static AuthService doctorAuth;
    private static AuthService nurseAuth;
    private static AuthService pharmAuth;

    @BeforeAll
    static void setupIsolatedDb() throws Exception {
        String testDbUrl = System.getenv("HMS_TEST_DB_URL");
        if (testDbUrl == null || testDbUrl.isBlank() || !testDbUrl.toLowerCase(Locale.ROOT).contains("hms_cmd_test")) {
            throw new IllegalStateException("HMS_TEST_DB_URL must point to hms_cmd_test.");
        }

        String adminUser = envOrDefault("HMS_TEST_ADMIN_USER", "postgres");
        String adminPass = envOrDefault("HMS_TEST_ADMIN_PASSWORD", "");
        try (Connection conn = DriverManager.getConnection(testDbUrl, adminUser, adminPass)) {
            ensureUser(conn, "p19_admin", Role.ADMIN);
            ensureUser(conn, "p19_doc", Role.DOCTOR);
            ensureUser(conn, "p19_nurse", Role.NURSE);
            ensureUser(conn, "p19_pharm", Role.PHARMACIST);
            doctorId = ensureDoctor(conn);
            patientId = ensurePatient(conn);
            medicineId = ensureMedicine(conn);
        }

        String appUser = envOrDefault("HMS_DB_USERNAME", "careplus_app");
        String appPass = System.getenv("HMS_DB_PASSWORD");
        if (appPass == null) appPass = DatabaseConfig.getProperty("db.password");
        DatabaseConfig.switchDatabase(testDbUrl, appUser, appPass);

        adminAuth = login("p19_admin");
        doctorAuth = login("p19_doc");
        nurseAuth = login("p19_nurse");
        pharmAuth = login("p19_pharm");
    }

    @Test
    @Order(1)
    void encountersNotesFinalizationAndAmendmentsWorkWithAdminRestrictions() {
        ClinicalEmrService docEmr = new ClinicalEmrService(new ClinicalEmrRepository(), doctorAuth, new AuditRepository());
        ClinicalEmrService adminEmr = new ClinicalEmrService(new ClinicalEmrRepository(), adminAuth, new AuditRepository());

        // Admin cannot access clinical records or create notes
        assertThrows(com.hms.exception.HmsException.class, () -> adminEmr.getNotesForPatient(patientId));

        ClinicalEncounter enc = new ClinicalEncounter();
        enc.setPatientId(patientId);
        enc.setDoctorId(doctorId);
        enc.setEncounterType("OPD_CONSULTATION");
        enc = docEmr.openEncounter(enc);
        encounterId = enc.getEncounterId();

        ClinicalNote draft = new ClinicalNote();
        draft.setEncounterId(encounterId);
        draft.setPatientId(patientId);
        draft.setChiefComplaint("Fever for 2 days");
        draft.setRecordedDiagnosis("Acute viral syndrome");
        draft.setTreatmentPlan("Rest and hydration");
        draft = docEmr.createNoteDraft(draft);

        ClinicalNote signed = docEmr.finalizeNote(draft.getNoteId());
        signedNoteId = signed.getNoteId();
        assertEquals("SIGNED", signed.getStatus());

        // Re-finalizing signed note is blocked
        assertThrows(ValidationException.class, () -> docEmr.finalizeNote(signedNoteId));

        // Amending creates version 2 while preserving version 1
        ClinicalNote upd = new ClinicalNote();
        upd.setRecordedDiagnosis("Confirmed seasonal viral fever");
        ClinicalNote v2 = docEmr.amendSignedNote(signedNoteId, upd, "Updated after review");
        assertEquals(2, v2.getVersionNo());
        assertEquals(signedNoteId, v2.getParentNoteId());
        assertEquals(2, docEmr.getNotesForPatient(patientId).size());
    }

    @Test
    @Order(2)
    void nurseVitalsAllergiesAndClinicalDocumentStorageWork() throws Exception {
        ClinicalEmrService nurseEmr = new ClinicalEmrService(new ClinicalEmrRepository(), nurseAuth, new AuditRepository());
        ClinicalEmrService docEmr = new ClinicalEmrService(new ClinicalEmrRepository(), doctorAuth, new AuditRepository());

        PatientAllergy al = new PatientAllergy();
        al.setPatientId(patientId);
        al.setRecordStatus("KNOWN_ALLERGY");
        al.setAllergen("Penicillin");
        al.setReactionDescription("Rash");
        al.setSeverity("MODERATE");
        nurseEmr.recordAllergy(al);
        assertEquals(1, docEmr.getAllergiesForPatient(patientId).size());

        VitalSign vs = new VitalSign();
        vs.setPatientId(patientId);
        vs.setEncounterId(encounterId);
        vs.setObservationType("TEMP");
        vs.setMeasurementValue("38.2");
        vs.setUnit("C");
        nurseEmr.recordVitalSign(vs);
        assertEquals(1, docEmr.getVitalsForPatient(patientId).size());

        Path tmp = Files.createTempFile("p19_ext_report_", ".txt");
        Files.writeString(tmp, "Synthetic external lab report");
        ClinicalDocument doc = docEmr.storeClinicalDocument(patientId, encounterId, "EXTERNAL_REPORT", tmp, "Scanned report");
        assertNotNull(doc.getSha256Hash());
        assertEquals(1, docEmr.getDocumentsForPatient(patientId).size());
        Files.deleteIfExists(tmp);
        Files.deleteIfExists(Path.of(doc.getStoredPath()));
    }

    @Test
    @Order(3)
    void prescriptionLifecycleAndConcurrentPartialDispensingPreventOverDispense() throws Exception {
        PrescriptionService docRx = new PrescriptionService(
                new PrescriptionRepository(), new BillingService(), doctorAuth, new AuditRepository());
        PrescriptionService adminRx = new PrescriptionService(
                new PrescriptionRepository(), new BillingService(), adminAuth, new AuditRepository());
        PrescriptionService pharmRx = new PrescriptionService(
                new PrescriptionRepository(), new BillingService(), pharmAuth, new AuditRepository());

        // Admin cannot create or finalize prescriptions
        Prescription rx = new Prescription();
        rx.setPatientId(patientId);
        rx.setPrescribingDoctorId(doctorId);
        rx.setEncounterId(encounterId);
        PrescriptionItem it = new PrescriptionItem();
        it.setMedicineId(medicineId);
        it.setDosageInstructions("1 tablet");
        it.setFrequency("BID");
        it.setDurationText("5 days");
        it.setPrescribedQty(5);
        rx.getItems().add(it);
        assertThrows(com.hms.exception.HmsException.class, () -> adminRx.createDraft(rx));

        Prescription draft = docRx.createDraft(rx);
        prescriptionId = draft.getPrescriptionId();
        rxItemId = draft.getItems().get(0).getRxItemId();

        // Pharmacist cannot dispense DRAFT prescription
        assertThrows(ValidationException.class,
                () -> pharmRx.dispensePrescription(prescriptionId, Map.of(rxItemId, 2), BigDecimal.ZERO, null, null));

        docRx.finalizePrescription(prescriptionId);

        // Partial dispense 2 units
        Invoice inv1 = pharmRx.dispensePrescription(prescriptionId, Map.of(rxItemId, 2), BigDecimal.ZERO, null, null);
        assertNotNull(inv1.getInvoiceNo());
        assertEquals("PARTIALLY_DISPENSED", docRx.getPrescription(prescriptionId).getStatus());

        // Concurrent dispense of 3 units across 3 threads (only 3 remaining, so only 1 thread can succeed!)
        ExecutorService pool = Executors.newFixedThreadPool(3);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger(0);
        AtomicInteger fail = new AtomicInteger(0);
        for (int i = 0; i < 3; i++) {
            pool.submit(() -> {
                latch.await();
                try {
                    pharmRx.dispensePrescription(prescriptionId, Map.of(rxItemId, 3), BigDecimal.ZERO, null, null);
                    ok.incrementAndGet();
                } catch (ValidationException ve) {
                    fail.incrementAndGet();
                }
                return null;
            });
        }
        latch.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(15, TimeUnit.SECONDS));
        assertEquals(1, ok.get());
        assertEquals(2, fail.get());
        assertEquals("DISPENSED", docRx.getPrescription(prescriptionId).getStatus());
    }

    private static int ensureUser(Connection conn, String username, Role role) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT user_id FROM users WHERE username = ?")) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        }
        String hash = BCrypt.hashpw("TestPass123!", BCrypt.gensalt(4));
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO users (branch_id, username, password_hash, full_name, role, is_active, must_change_password)
                VALUES (1, ?, ?, ?, ?, TRUE, FALSE)
                RETURNING user_id
                """)) {
            ps.setString(1, username);
            ps.setString(2, hash);
            ps.setString(3, username);
            ps.setString(4, role.name());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private static int ensureDoctor(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT doctor_id FROM doctors WHERE branch_id = 1 AND is_active = TRUE LIMIT 1")) {
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        }
        throw new IllegalStateException("Expected active doctor.");
    }

    private static int ensurePatient(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT patient_id FROM patients WHERE branch_id = 1 LIMIT 1")) {
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        }
        throw new IllegalStateException("Expected patient.");
    }

    private static int ensureMedicine(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT medicine_id FROM medicines WHERE branch_id = 1 AND stock_qty >= 10 LIMIT 1")) {
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        }
        throw new IllegalStateException("Expected medicine with stock >= 10.");
    }

    private static AuthService login(String username) {
        AuthService auth = new AuthService(new UserRepository(), new LoginAttemptService(), new AuditService(new AuditRepository()));
        auth.login(username, "TestPass123!");
        return auth;
    }

    private static String envOrDefault(String key, String def) {
        String v = System.getenv(key);
        return v == null ? def : v;
    }
}
