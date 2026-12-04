package com.hms.integration;

import com.hms.config.DatabaseConfig;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AuditRepository;
import com.hms.repository.ExpenseBudgetRepository;
import com.hms.repository.UserRepository;
import com.hms.security.LoginAttemptService;
import com.hms.service.AuditService;
import com.hms.service.AuthService;
import com.hms.service.ExpenseBudgetService;
import org.junit.jupiter.api.*;
import org.mindrot.jbcrypt.BCrypt;

import java.math.BigDecimal;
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
class Phase20ExpenseIntegrationTest {

    private static AuthService admin1Auth;
    private static AuthService admin2Auth;
    private static AuthService billingAuth;
    private static int categoryId;
    private static int expenseId;
    private static int empUserId;

    @BeforeAll
    static void setupIsolatedDb() throws Exception {
        String testDbUrl = System.getenv("HMS_TEST_DB_URL");
        if (testDbUrl == null || testDbUrl.isBlank() || !testDbUrl.toLowerCase(Locale.ROOT).contains("hms_cmd_test")) {
            throw new IllegalStateException("HMS_TEST_DB_URL must point to hms_cmd_test.");
        }
        String adminUser = envOrDefault("HMS_TEST_ADMIN_USER", "postgres");
        String adminPass = envOrDefault("HMS_TEST_ADMIN_PASSWORD", "");
        try (Connection conn = DriverManager.getConnection(testDbUrl, adminUser, adminPass)) {
            ensureUser(conn, "p20_admin1", Role.ADMIN);
            ensureUser(conn, "p20_admin2", Role.ADMIN);
            ensureUser(conn, "p20_billing", Role.BILLING);
            empUserId = ensureUser(conn, "p20_staff", Role.NURSE);
        }

        String appUser = envOrDefault("HMS_DB_USERNAME", "careplus_app");
        String appPass = System.getenv("HMS_DB_PASSWORD");
        if (appPass == null) appPass = DatabaseConfig.getProperty("db.password");
        DatabaseConfig.switchDatabase(testDbUrl, appUser, appPass);

        admin1Auth = login("p20_admin1");
        admin2Auth = login("p20_admin2");
        billingAuth = login("p20_billing");
    }

    @Test
    @Order(1)
    void expenseLifecycleMakerCheckerPartialAndFullPaymentsAndReversal() {
        ExpenseBudgetService billingExp = new ExpenseBudgetService(new ExpenseBudgetRepository(), billingAuth, new AuditRepository());
        ExpenseBudgetService admin1Exp = new ExpenseBudgetService(new ExpenseBudgetRepository(), admin1Auth, new AuditRepository());
        ExpenseBudgetService admin2Exp = new ExpenseBudgetService(new ExpenseBudgetRepository(), admin2Auth, new AuditRepository());

        List<ExpenseCategory> cats = billingExp.getCategories(false);
        assertFalse(cats.isEmpty());
        categoryId = cats.get(0).getCategoryId();

        HospitalExpense draft = new HospitalExpense();
        draft.setCategoryId(categoryId);
        draft.setVendorName("Metro Utilities");
        draft.setDescription("Generator diesel refill");
        draft.setExpenseDate(LocalDate.now());
        draft.setAmount(new BigDecimal("1000.00"));
        draft.setTaxAmount(new BigDecimal("180.00"));
        draft = billingExp.createDraftExpense(draft);
        expenseId = draft.getExpenseId();
        assertEquals("DRAFT", draft.getStatus());
        assertEquals(new BigDecimal("1180.00"), draft.getTotalAmount());

        HospitalExpense pending = billingExp.submitExpense(expenseId);
        assertEquals("PENDING_APPROVAL", pending.getStatus());

        // Billing cannot approve
        assertThrows(com.hms.exception.HmsException.class, () -> billingExp.approveExpense(expenseId, "self"));

        // Creator cannot self-approve; second admin approves
        HospitalExpense approved = admin2Exp.approveExpense(expenseId, "Verified fuel bill");
        assertEquals("APPROVED", approved.getStatus());

        // Partial payment
        ExpensePayment p1 = billingExp.recordExpensePayment(expenseId, new BigDecimal("500.00"), "BANK_TRANSFER", "UTR-201");
        assertEquals(new BigDecimal("500.00"), p1.getAmount());

        // Overpayment blocked
        assertThrows(ValidationException.class,
                () -> billingExp.recordExpensePayment(expenseId, new BigDecimal("700.00"), "CASH", "OVER"));

        // Remaining payment completes settlement
        ExpensePayment p2 = billingExp.recordExpensePayment(expenseId, new BigDecimal("680.00"), "UPI", "UTR-202");
        assertEquals(new BigDecimal("680.00"), p2.getAmount());

        // Reversal of paid expense creates negative/reversed audit state
        HospitalExpense reversed = admin1Exp.reverseExpense(expenseId, "Duplicate vendor entry");
        assertEquals("REVERSED", reversed.getStatus());
    }

    @Test
    @Order(2)
    void compensationBudgetsAndAlertsWorkEndToEnd() {
        ExpenseBudgetService admin1Exp = new ExpenseBudgetService(new ExpenseBudgetRepository(), admin1Auth, new AuditRepository());
        ExpenseBudgetService billingExp = new ExpenseBudgetService(new ExpenseBudgetRepository(), billingAuth, new AuditRepository());

        // Billing cannot record compensation
        EmployeeCompensation blocked = new EmployeeCompensation();
        blocked.setEmployeeUserId(empUserId);
        blocked.setCompensationPeriod("2026-12");
        blocked.setBaseAmount(new BigDecimal("35000.00"));
        assertThrows(com.hms.exception.HmsException.class, () -> billingExp.recordCompensation(blocked));

        EmployeeCompensation comp = new EmployeeCompensation();
        comp.setEmployeeUserId(empUserId);
        comp.setCompensationPeriod("2026-12");
        comp.setBaseAmount(new BigDecimal("35000.00"));
        comp.setAdditionalAmount(new BigDecimal("2500.00"));
        comp.setDeductionsAmount(new BigDecimal("1500.00"));
        EmployeeCompensation savedComp = admin1Exp.recordCompensation(comp);
        assertEquals(new BigDecimal("36000.00"), savedComp.getNetPayable());
        assertNotNull(savedComp.getExpenseId());

        // Save budget v1 then v2 for 2026-12
        HospitalBudget b1 = new HospitalBudget();
        b1.setFinancialPeriod("2026-12");
        b1.setCategoryId(categoryId);
        b1.setPlannedAmount(new BigDecimal("20000.00"));
        b1.setApprovedAmount(new BigDecimal("20000.00"));
        HospitalBudget savedB1 = admin1Exp.saveBudget(b1);
        assertEquals(1, savedB1.getVersionNo());

        HospitalBudget b2 = new HospitalBudget();
        b2.setFinancialPeriod("2026-12");
        b2.setCategoryId(categoryId);
        b2.setPlannedAmount(new BigDecimal("25000.00"));
        b2.setApprovedAmount(new BigDecimal("25000.00"));
        HospitalBudget savedB2 = admin1Exp.saveBudget(b2);
        assertEquals(2, savedB2.getVersionNo());

        List<HospitalBudget> variance = admin1Exp.getBudgetVariance("2026-12");
        assertFalse(variance.isEmpty());

        List<BusinessAlert> alerts = admin1Exp.getActiveAlerts();
        assertNotNull(alerts);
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
