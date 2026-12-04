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
import java.sql.*;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "HMS_RUN_DB_TESTS", matches = "true")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Phase18IpdIntegrationTest {

    private static int doctorId;
    private static int patientId1;
    private static int patientId2;
    private static int wardId;
    private static int roomId;
    private static int bed1Id;
    private static int bed2Id;
    private static int admissionId;
    private static int medicineId;

    private static AuthService adminAuth;
    private static AuthService doctorAuth;
    private static AuthService receptionAuth;
    private static AuthService billingAuth;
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
            ensureUser(conn, "p18_admin", Role.ADMIN);
            ensureUser(conn, "p18_doc", Role.DOCTOR);
            ensureUser(conn, "p18_rec", Role.RECEPTION);
            ensureUser(conn, "p18_bill", Role.BILLING);
            ensureUser(conn, "p18_pharm", Role.PHARMACIST);
            doctorId = ensureDoctor(conn);
            patientId1 = ensurePatient(conn, "UHID-P18-001", "P18 Patient One");
            patientId2 = ensurePatient(conn, "UHID-P18-002", "P18 Patient Two");
            medicineId = ensureMedicine(conn);
        }

        String appUser = envOrDefault("HMS_DB_USERNAME", "careplus_app");
        String appPass = System.getenv("HMS_DB_PASSWORD");
        if (appPass == null) appPass = DatabaseConfig.getProperty("db.password");
        DatabaseConfig.switchDatabase(testDbUrl, appUser, appPass);

        adminAuth = login("p18_admin");
        doctorAuth = login("p18_doc");
        receptionAuth = login("p18_rec");
        billingAuth = login("p18_bill");
        pharmAuth = login("p18_pharm");
    }

    @Test
    @Order(1)
    void wardRoomBedCreationAndReservationExpiryWork() throws Exception {
        WardRoomBedService adminBedSvc = new WardRoomBedService(new WardRoomBedRepository(), adminAuth, new AuditRepository());
        WardRoomBedService recBedSvc = new WardRoomBedService(new WardRoomBedRepository(), receptionAuth, new AuditRepository());

        Ward w = new Ward();
        w.setWardCode("WARD-P18");
        w.setWardName("Phase 18 Isolation Ward");
        w.setWardCategory("ISOLATION");
        w = adminBedSvc.createWard(w);
        wardId = w.getWardId();

        // Duplicate ward code blocked
        Ward dup = new Ward();
        dup.setWardCode("WARD-P18");
        dup.setWardName("Other Name");
        dup.setWardCategory("ISOLATION");
        assertThrows(ValidationException.class, () -> adminBedSvc.createWard(dup));

        Room r = new Room();
        r.setWardId(wardId);
        r.setRoomNumber("ISO-101");
        r.setRoomCategory("ISOLATION");
        r.setCapacity(2);
        r.setStandardCharge(new BigDecimal("3000.00"));
        r = adminBedSvc.createRoom(r);
        roomId = r.getRoomId();

        Bed b1 = new Bed();
        b1.setWardId(wardId);
        b1.setRoomId(roomId);
        b1.setBedNumber("ISO-B1");
        b1.setBedCategory("ISOLATION");
        b1.setDailyRate(new BigDecimal("3000.00"));
        b1 = adminBedSvc.registerBed(b1);
        bed1Id = b1.getBedId();

        Bed b2 = new Bed();
        b2.setWardId(wardId);
        b2.setRoomId(roomId);
        b2.setBedNumber("ISO-B2");
        b2.setBedCategory("ISOLATION");
        b2.setDailyRate(new BigDecimal("4000.00"));
        b2 = adminBedSvc.registerBed(b2);
        bed2Id = b2.getBedId();

        // Reserve bed1, expire it via timestamp update, and verify releaseExpiredReservations frees it
        BedReservation res = recBedSvc.reserveBed(bed1Id, patientId1, 2, "Pending arrival");
        assertEquals("ACTIVE", res.getStatus());

        String adminUser = envOrDefault("HMS_TEST_ADMIN_USER", "postgres");
        String adminPass = envOrDefault("HMS_TEST_ADMIN_PASSWORD", "");
        try (Connection c = DriverManager.getConnection(System.getenv("HMS_TEST_DB_URL"), adminUser, adminPass);
                PreparedStatement ps = c.prepareStatement(
                        "UPDATE bed_reservations SET expires_at = CURRENT_TIMESTAMP - INTERVAL '1 minute' WHERE reservation_id = ?")) {
            ps.setInt(1, res.getReservationId());
            ps.executeUpdate();
        }
        int released = recBedSvc.releaseExpiredReservations();
        assertTrue(released >= 1);
    }

    @Test
    @Order(2)
    void concurrentBedAdmissionAllowsOnlyOnePatient() throws Exception {
        IpdService recIpd = new IpdService(new IpdRepository(), new BillingService(), receptionAuth, new AuditRepository());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger(0);
        AtomicInteger fail = new AtomicInteger(0);

        for (int pid : List.of(patientId1, patientId2)) {
            pool.submit(() -> {
                latch.await();
                IpdAdmission req = new IpdAdmission();
                req.setPatientId(pid);
                req.setDoctorId(doctorId);
                req.setBedId(bed1Id);
                req.setAdmissionType("EMERGENCY");
                req.setAdmissionReason("Observation");
                req.setEmergencyExceptionFlag(true);
                try {
                    IpdAdmission saved = recIpd.admitPatientAdvanced(req);
                    admissionId = saved.getAdmissionId();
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
        assertEquals(1, fail.get());
    }

    @Test
    @Order(3)
    void transferPreservesOccupancyHistoryAndOccupiedBedCannotDeactivate() {
        IpdService recIpd = new IpdService(new IpdRepository(), new BillingService(), receptionAuth, new AuditRepository());
        WardRoomBedService adminBedSvc = new WardRoomBedService(new WardRoomBedRepository(), adminAuth, new AuditRepository());

        // Cannot deactivate occupied bed1
        assertThrows(ValidationException.class,
                () -> adminBedSvc.updateBedOperationalState(bed1Id, null, null, false, false));

        // Transfer from bed1 (3000) to bed2 (4000)
        IpdAdmission moved = recIpd.transferPatient(admissionId, bed2Id, null, "Step-up care");
        assertEquals(bed2Id, moved.getBedId());

        List<BedOccupancyRecord> hist = recIpd.getOccupancyHistory(admissionId);
        assertEquals(2, hist.size());
        assertNotNull(hist.get(0).getEndedAt());
        assertNull(hist.get(1).getEndedAt());
        assertEquals(new BigDecimal("3000.00"), hist.get(0).getDailyRateSnapshot());
        assertEquals(new BigDecimal("4000.00"), hist.get(1).getDailyRateSnapshot());
    }

    @Test
    @Order(4)
    void chargesPharmacyDeductionAndAdvanceAllocationReconcile() {
        IpdService pharmIpd = new IpdService(new IpdRepository(), new BillingService(), pharmAuth, new AuditRepository());
        IpdService billIpd = new IpdService(new IpdRepository(), new BillingService(), billingAuth, new AuditRepository());

        // Post pharmacy charge (deducts FEFO stock) with idempotency key
        IpdCharge phCharge = new IpdCharge();
        phCharge.setAdmissionId(admissionId);
        phCharge.setChargeCategory("PHARMACY");
        phCharge.setMedicineId(medicineId);
        phCharge.setQuantity(2);
        phCharge.setIdempotencyKey("P18-PH-1");
        pharmIpd.postIpdCharge(phCharge, true);

        // Duplicate idempotency key rejected
        assertThrows(ValidationException.class, () -> pharmIpd.postIpdCharge(phCharge, true));

        // Collect advance payment
        IpdAdvance adv = new IpdAdvance();
        adv.setAdmissionId(admissionId);
        adv.setAmount(new BigDecimal("2000.00"));
        adv.setPaymentMode(PaymentMode.CASH);
        billIpd.collectAdvance(adv);

        IpdFinancialSummary summary = billIpd.getAdmissionFinancialSummary(admissionId);
        // 2 bed segments (min 1 day each = 3000 + 4000 = 7000) + pharmacy charge
        assertTrue(summary.accommodationCharges().compareTo(new BigDecimal("7000.00")) >= 0);
        assertEquals(0, new BigDecimal("2000.00").compareTo(summary.unallocatedAdvances()));
        assertTrue(summary.outstandingBalance().compareTo(BigDecimal.ZERO) > 0);
    }

    @Test
    @Order(5)
    void clinicalAndAdminDischargeSeparationAndCleaningRequirementWork() throws Exception {
        IpdService recIpd = new IpdService(new IpdRepository(), new BillingService(), receptionAuth, new AuditRepository());
        IpdService docIpd = new IpdService(new IpdRepository(), new BillingService(), doctorAuth, new AuditRepository());
        IpdService billIpd = new IpdService(new IpdRepository(), new BillingService(), billingAuth, new AuditRepository());
        WardRoomBedService adminBedSvc = new WardRoomBedService(new WardRoomBedRepository(), adminAuth, new AuditRepository());

        // Admin discharge blocked before clinical authorization
        assertThrows(ValidationException.class, () -> recIpd.completeAdminDischarge(admissionId));

        recIpd.requestDischarge(admissionId);
        // Billing cannot authorize clinical discharge
        assertThrows(com.hms.exception.HmsException.class, () -> billIpd.authorizeClinicalDischarge(admissionId));

        docIpd.authorizeClinicalDischarge(admissionId);

        // Finalize billing with remaining balance unpaid (outstanding allowed!)
        Invoice finalInv = billIpd.finalizeIpdBilling(admissionId, BigDecimal.ZERO, null, null);
        assertEquals(0, new BigDecimal("2000.00").compareTo(finalInv.getPaidAmount())); // advance applied once

        // Complete administrative discharge despite outstanding balance
        IpdAdmission dis = recIpd.completeAdminDischarge(admissionId);
        assertEquals("DISCHARGED", dis.getStatus());

        // Duplicate discharge blocked
        assertThrows(ValidationException.class, () -> recIpd.completeAdminDischarge(admissionId));

        // Bed2 should now be in CLEANING status, and cannot become AVAILABLE without cleaning confirmation
        assertThrows(ValidationException.class,
                () -> adminBedSvc.updateBedOperationalState(bed2Id, null, BedStatus.AVAILABLE, null, false));
        Bed cleaned = adminBedSvc.updateBedOperationalState(bed2Id, null, BedStatus.AVAILABLE, null, true);
        assertEquals("AVAILABLE", cleaned.getStatus());

        // Analytics and Dashboard work with zero-safe denominators
        assertNotNull(billIpd.getDashboardSummary());
        assertNotNull(billIpd.getAnalyticsReport(null, null));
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
                VALUES (1, ?, ?, 35, 'MALE', '9000018000', TRUE)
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

    private static int ensureMedicine(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT medicine_id FROM medicines WHERE branch_id = 1 AND stock_qty >= 5 LIMIT 1")) {
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        }
        throw new IllegalStateException("Expected medicine with stock >= 5.");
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
