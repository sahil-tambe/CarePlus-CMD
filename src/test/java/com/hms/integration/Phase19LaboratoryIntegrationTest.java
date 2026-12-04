package com.hms.integration;

import com.hms.config.DatabaseConfig;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.*;
import com.hms.security.LoginAttemptService;
import com.hms.service.*;
import org.junit.jupiter.api.*;
import org.mindrot.jbcrypt.BCrypt;

import java.sql.*;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "HMS_RUN_DB_TESTS", matches = "true")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Phase19LaboratoryIntegrationTest {

    private static int doctorId;
    private static int patientId1;
    private static int patientId2;
    private static int orderId;
    private static int orderItemId;
    private static int specimenId;
    private static int resultId;

    private static AuthService doctorAuth;
    private static AuthService nurseAuth;
    private static AuthService techAuth;
    private static AuthService verifierAuth;

    @BeforeAll
    static void setupIsolatedDb() throws Exception {
        String testDbUrl = System.getenv("HMS_TEST_DB_URL");
        if (testDbUrl == null || testDbUrl.isBlank() || !testDbUrl.toLowerCase(Locale.ROOT).contains("hms_cmd_test")) {
            throw new IllegalStateException("HMS_TEST_DB_URL must point to hms_cmd_test.");
        }

        String adminUser = envOrDefault("HMS_TEST_ADMIN_USER", "postgres");
        String adminPass = envOrDefault("HMS_TEST_ADMIN_PASSWORD", "");
        try (Connection conn = DriverManager.getConnection(testDbUrl, adminUser, adminPass)) {
            ensureUser(conn, "p19l_doc", Role.DOCTOR);
            ensureUser(conn, "p19l_nurse", Role.NURSE);
            ensureUser(conn, "p19l_tech", Role.LAB_TECHNICIAN);
            ensureUser(conn, "p19l_ver", Role.LAB_VERIFIER);
            doctorId = ensureDoctor(conn);
            patientId1 = ensurePatient(conn, "UHID-P19L-1", "Lab Patient One");
            patientId2 = ensurePatient(conn, "UHID-P19L-2", "Lab Patient Two");
        }

        String appUser = envOrDefault("HMS_DB_USERNAME", "careplus_app");
        String appPass = System.getenv("HMS_DB_PASSWORD");
        if (appPass == null) appPass = DatabaseConfig.getProperty("db.password");
        DatabaseConfig.switchDatabase(testDbUrl, appUser, appPass);

        doctorAuth = login("p19l_doc");
        nurseAuth = login("p19l_nurse");
        techAuth = login("p19l_tech");
        verifierAuth = login("p19l_ver");
    }

    @Test
    @Order(1)
    void labOrderSpecimenRejectionAndRecollectionWork() {
        LaboratoryService docLab = new LaboratoryService(new LaboratoryRepository(), doctorAuth, new AuditRepository());
        LaboratoryService nurseLab = new LaboratoryService(new LaboratoryRepository(), nurseAuth, new AuditRepository());
        LaboratoryService techLab = new LaboratoryService(new LaboratoryRepository(), techAuth, new AuditRepository());

        List<LabTest> tests = docLab.getActiveTests();
        assertFalse(tests.isEmpty());

        LabOrder order = new LabOrder();
        order.setPatientId(patientId1);
        order.setOrderingDoctorId(doctorId);
        order.setPriority("URGENT");
        order = docLab.createOrder(order, List.of(tests.get(0).getTestId()));
        orderId = order.getOrderId();
        orderItemId = order.getItems().get(0).getOrderItemId();

        // Specimen assigned to wrong patient rejected
        assertThrows(ValidationException.class,
                () -> nurseLab.collectSpecimen(orderId, patientId2, "EDTA Whole Blood", null));

        LabSpecimen sp1 = nurseLab.collectSpecimen(orderId, patientId1, "EDTA Whole Blood", null);
        LabSpecimen rej = techLab.rejectSpecimen(sp1.getSpecimenId(), "Hemolyzed sample");
        assertEquals("REJECTED", rej.getStatus());

        LabSpecimen sp2 = nurseLab.collectSpecimen(orderId, patientId1, "EDTA Whole Blood", sp1.getSpecimenId());
        LabSpecimen rec = techLab.receiveSpecimen(sp2.getSpecimenId());
        specimenId = rec.getSpecimenId();
        assertEquals("RECEIVED", rec.getStatus());
    }

    @Test
    @Order(2)
    void labResultEntryIndependentVerificationReleaseAndAmendmentWork() {
        LaboratoryService techLab = new LaboratoryService(new LaboratoryRepository(), techAuth, new AuditRepository());
        LaboratoryService verLab = new LaboratoryService(new LaboratoryRepository(), verifierAuth, new AuditRepository());

        LabResult r = new LabResult();
        r.setOrderItemId(orderItemId);
        r.setResultType("NUMERIC");
        r.setResultValue("14.2");
        r.setUnit("g/dL");
        r.setApplicableReferenceRange("13.0 - 17.0 g/dL");
        r = techLab.enterResult(r);
        resultId = r.getResultId();
        assertEquals("DRAFT", r.getStatus());

        // Tech cannot verify or release
        assertThrows(com.hms.exception.HmsException.class, () -> techLab.verifyResult(resultId));
        assertThrows(ValidationException.class, () -> verLab.releaseOrderReport(orderId)); // unverified draft

        LabResult ver = verLab.verifyResult(resultId);
        assertEquals("VERIFIED", ver.getStatus());

        LabOrder rel = verLab.releaseOrderReport(orderId);
        assertEquals("RELEASED", rel.getStatus());

        // Formal amendment preserves original and creates v2
        LabResult v2 = verLab.amendVerifiedResult(resultId, "14.4", "g/dL", "Calibration check");
        assertEquals(2, v2.getVersionNo());
        assertEquals(resultId, v2.getParentResultId());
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

    private static int ensurePatient(Connection conn, String uhid, String name) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT patient_id FROM patients WHERE uhid = ?")) {
            ps.setString(1, uhid);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        }
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO patients (branch_id, uhid, full_name, age, gender, phone, is_active)
                VALUES (1, ?, ?, 40, 'FEMALE', '9000019000', TRUE)
                RETURNING patient_id
                """)) {
            ps.setString(1, uhid);
            ps.setString(2, name);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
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
