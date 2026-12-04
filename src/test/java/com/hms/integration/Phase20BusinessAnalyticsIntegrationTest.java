package com.hms.integration;

import com.hms.config.DatabaseConfig;
import com.hms.model.*;
import com.hms.repository.AuditRepository;
import com.hms.repository.BusinessAnalyticsRepository;
import com.hms.repository.UserRepository;
import com.hms.security.LoginAttemptService;
import com.hms.service.AuditService;
import com.hms.service.AuthService;
import com.hms.service.BusinessAnalyticsService;
import com.hms.util.CsvExporter;
import com.hms.util.PdfReceiptGenerator;
import org.junit.jupiter.api.*;
import org.mindrot.jbcrypt.BCrypt;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "HMS_RUN_DB_TESTS", matches = "true")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Phase20BusinessAnalyticsIntegrationTest {

    private static AuthService adminAuth;
    private static AuthService doctorAuth;
    private static int adminUserId;

    @BeforeAll
    static void setupIsolatedDb() throws Exception {
        String testDbUrl = System.getenv("HMS_TEST_DB_URL");
        if (testDbUrl == null || testDbUrl.isBlank() || !testDbUrl.toLowerCase(Locale.ROOT).contains("hms_cmd_test")) {
            throw new IllegalStateException("HMS_TEST_DB_URL must point to hms_cmd_test.");
        }
        String adminUser = envOrDefault("HMS_TEST_ADMIN_USER", "postgres");
        String adminPass = envOrDefault("HMS_TEST_ADMIN_PASSWORD", "");
        try (Connection conn = DriverManager.getConnection(testDbUrl, adminUser, adminPass)) {
            adminUserId = ensureUser(conn, "p20_bi_admin", Role.ADMIN);
            ensureUser(conn, "p20_bi_doc", Role.DOCTOR);
        }

        String appUser = envOrDefault("HMS_DB_USERNAME", "careplus_app");
        String appPass = System.getenv("HMS_DB_PASSWORD");
        if (appPass == null) appPass = DatabaseConfig.getProperty("db.password");
        DatabaseConfig.switchDatabase(testDbUrl, appUser, appPass);

        adminAuth = login("p20_bi_admin");
        doctorAuth = login("p20_bi_doc");
    }

    @Test
    @Order(1)
    void ownerDashboardCashFlowProfitabilityAndReconciliationWorkAccurately() throws Exception {
        BusinessAnalyticsService adminBi = new BusinessAnalyticsService(
                new BusinessAnalyticsRepository(), adminAuth, new AuditRepository());
        BusinessAnalyticsService docBi = new BusinessAnalyticsService(
                new BusinessAnalyticsRepository(), doctorAuth, new AuditRepository());

        LocalDate from = LocalDate.of(2020, 1, 1);
        LocalDate to = LocalDate.now(BusinessAnalyticsRepository.HOSPITAL_ZONE).plusDays(1);

        // Unauthorized role blocked
        assertThrows(com.hms.exception.HmsException.class, () -> docBi.getOwnerDashboard(from, to));

        OwnerDashboardSummary dash = adminBi.getOwnerDashboard(from, to);
        assertTrue(dash.grossBilled().compareTo(BigDecimal.ZERO) >= 0);
        assertTrue(dash.totalRegisteredPatients() >= 1);
        assertTrue(dash.availableBeds() + dash.occupiedBeds() >= 1);

        CashFlowSummary cf = adminBi.getCashFlowSummary(from, to);
        assertEquals(
                cf.verifiedPatientCollections().add(cf.advancePaymentsReceived())
                        .subtract(cf.verifiedRefunds())
                        .subtract(cf.supplierPaymentsOutflow())
                        .subtract(cf.operatingExpensePaymentsOutflow()),
                cf.netRecordedCashMovement()
        );

        ProfitabilitySummary prof = adminBi.getProfitabilitySummary(from, to);
        assertNotNull(prof.disclaimer());
        assertEquals(prof.pharmacySalesRevenue().subtract(prof.knownCostOfGoodsSold()), prof.pharmacyGrossMargin());

        assertNotNull(adminBi.getRevenueByChannel(from, to));
        assertNotNull(adminBi.getReceivablesAging());
        assertNotNull(adminBi.getDepartmentPerformance(from, to));
        assertNotNull(adminBi.getDoctorPerformance(from, to));
        assertNotNull(adminBi.getIpdAnalytics(from, to));
        assertNotNull(adminBi.getLabAnalytics(from, to));

        ReconciliationReport rec = adminBi.runCrossModuleReconciliation();
        assertNotNull(rec);
        assertTrue(rec.inventoryBatchMismatches() >= 0);
        assertNotNull(rec.discrepancies());
    }

    @Test
    @Order(2)
    void executiveExportsAndSyntheticPerformanceBenchmarkPass() throws Exception {
        BusinessAnalyticsService adminBi = new BusinessAnalyticsService(
                new BusinessAnalyticsRepository(), adminAuth, new AuditRepository());
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.now(BusinessAnalyticsRepository.HOSPITAL_ZONE);

        // Insert 200 synthetic approved expenses into hms_cmd_test under careplus_app to measure BI query speed
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO hospital_expenses
                     (branch_id, expense_no, category_id, vendor_name, description, expense_date,
                      amount, tax_amount, total_amount, paid_amount, status, recorded_by, approved_by, approved_at)
                     VALUES (1, ?, 1, 'PerfVendor', 'Synthetic perf expense', ?, 100.00, 0.00, 100.00, 0.00,
                             'APPROVED', ?, ?, CURRENT_TIMESTAMP)
                     """)) {
            for (int i = 1; i <= 200; i++) {
                ps.setString(1, "EXP-PERF-" + System.currentTimeMillis() + "-" + i);
                ps.setDate(2, java.sql.Date.valueOf(to));
                ps.setInt(3, adminUserId);
                ps.setInt(4, adminUserId);
                ps.addBatch();
            }
            ps.executeBatch();
        }

        long t0 = System.nanoTime();
        OwnerDashboardSummary dash = adminBi.getOwnerDashboard(from, to);
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000;
        assertTrue(dash.operatingExpensesApproved().compareTo(new BigDecimal("20000.00")) >= 0);
        assertTrue(elapsedMs < 3000, "Dashboard query took too long: " + elapsedMs + " ms");

        String stamp = String.valueOf(System.currentTimeMillis());
        Path csv = CsvExporter.exportManagementReportCsv(
                "Owner Dashboard",
                List.of("Metric", "Value"),
                List.<String[]>of(new String[]{"Adjusted Billed", dash.adjustedBilled().toPlainString()}),
                "bi_test_" + stamp + ".csv");
        Path pdf = PdfReceiptGenerator.generateManagementReportPdf(
                "Owner Dashboard", from + " to " + to, "p20_bi_admin",
                List.of("Adjusted Billed: INR " + dash.adjustedBilled(), "Query Latency: " + elapsedMs + " ms"),
                "bi_test_" + stamp + ".pdf");
        try {
            assertTrue(Files.exists(csv) && Files.size(csv) > 0);
            assertTrue(Files.exists(pdf) && Files.size(pdf) > 0);
        } finally {
            Files.deleteIfExists(csv);
            Files.deleteIfExists(pdf);
        }
    }

    private static int ensureUser(Connection conn, String username, Role role) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT user_id FROM users WHERE username = ?")) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        }
        String hash = BCrypt.hashpw("TestPass123!", BCrypt.gensalt(10));
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO users (branch_id, username, password_hash, full_name, role, is_active) " +
                        "VALUES (1, ?, ?, ?, ?, TRUE) RETURNING user_id")) {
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
