package com.hms.service;

import com.hms.exception.HmsException;
import com.hms.exception.ValidationException;
import com.hms.model.HospitalBudget;
import com.hms.model.HospitalExpense;
import com.hms.model.Role;
import com.hms.model.User;
import com.hms.repository.AuditRepository;
import com.hms.repository.BusinessAnalyticsRepository;
import com.hms.repository.ExpenseBudgetRepository;
import com.hms.repository.UserRepository;
import com.hms.security.LoginAttemptService;
import com.hms.security.Permission;
import com.hms.security.RolePermissionPolicy;
import com.hms.util.CsvExporter;
import com.hms.util.PdfReceiptGenerator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class Phase20BusinessTest {

    private static AuthService stubAuth(Role role) {
        User u = new User();
        u.setUserId(101);
        u.setBranchId(1);
        u.setUsername("test_" + role.name().toLowerCase());
        u.setRole(role);
        return new AuthService(new UserRepository(), new LoginAttemptService(), new AuditService(new AuditRepository())) {
            @Override
            public User getCurrentUser() {
                return u;
            }

            @Override
            public boolean hasPermission(Permission permission) {
                return RolePermissionPolicy.hasPermission(role, permission);
            }
        };
    }

    @Test
    void rbacSeparatesExecutiveAnalyticsFromOperationalRoles() {
        assertTrue(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.VIEW_EXECUTIVE_DASHBOARD));
        assertTrue(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.VIEW_EXECUTIVE_FINANCIALS));
        assertTrue(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.APPROVE_EXPENSE));
        assertTrue(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.MANAGE_COMPENSATION_EXPENSE));
        assertTrue(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.RUN_RECONCILIATION));

        // Billing can create/pay operational expenses but cannot view executive BI or compensation
        assertTrue(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.CREATE_EXPENSE));
        assertTrue(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.RECORD_EXPENSE_PAYMENT));
        assertFalse(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.VIEW_EXECUTIVE_DASHBOARD));
        assertFalse(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.MANAGE_COMPENSATION_EXPENSE));
        assertFalse(RolePermissionPolicy.hasPermission(Role.BILLING, Permission.APPROVE_EXPENSE));

        // Clinical/front-office roles cannot access executive BI or expenses
        for (Role r : List.of(Role.DOCTOR, Role.NURSE, Role.PHARMACIST, Role.RECEPTION)) {
            assertFalse(RolePermissionPolicy.hasPermission(r, Permission.VIEW_EXECUTIVE_DASHBOARD));
            assertFalse(RolePermissionPolicy.hasPermission(r, Permission.CREATE_EXPENSE));
        }

        // Preserve Phase 19 clinical restriction on ADMIN
        assertFalse(RolePermissionPolicy.hasPermission(Role.ADMIN, Permission.VIEW_CLINICAL_RECORDS));
    }

    @Test
    void serviceLayerRejectsInvalidDateRangesAndNegativeExpenses() {
        assertThrows(IllegalArgumentException.class,
                () -> BusinessAnalyticsService.validateDateRange(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 1)));
        assertThrows(IllegalArgumentException.class,
                () -> BusinessAnalyticsService.validateDateRange(null, LocalDate.now()));

        ExpenseBudgetService expSvc = new ExpenseBudgetService(
                new ExpenseBudgetRepository(), stubAuth(Role.BILLING), new AuditRepository());
        HospitalExpense bad = new HospitalExpense();
        bad.setCategoryId(1);
        bad.setDescription("Negative test");
        bad.setAmount(new BigDecimal("-50.00"));
        assertThrows(ValidationException.class, () -> expSvc.createDraftExpense(bad));

        BusinessAnalyticsService biSvc = new BusinessAnalyticsService(
                new BusinessAnalyticsRepository(), stubAuth(Role.BILLING), new AuditRepository());
        assertThrows(HmsException.class,
                () -> biSvc.getOwnerDashboard(LocalDate.now().minusDays(7), LocalDate.now()));
    }

    @Test
    void expenseAndBudgetModelCalculationsUseBigDecimal() {
        HospitalExpense exp = new HospitalExpense();
        exp.setTotalAmount(new BigDecimal("1500.00"));
        exp.setPaidAmount(new BigDecimal("450.25"));
        assertEquals(new BigDecimal("1049.75"), exp.getOutstandingBalance());

        exp.setPaidAmount(new BigDecimal("1600.00"));
        assertEquals(BigDecimal.ZERO, exp.getOutstandingBalance());

        HospitalBudget budget = new HospitalBudget();
        budget.setApprovedAmount(new BigDecimal("50000.00"));
        budget.setActualExpense(new BigDecimal("12345.67"));
        assertEquals(new BigDecimal("37654.33"), budget.getRemainingBudget());
    }

    @Test
    void managementCsvAndPdfExportsPreventFormulaInjectionAndPathTraversalAndUse0600() throws Exception {
        String stamp = String.valueOf(System.currentTimeMillis());
        String csvName = "test_p20_" + stamp + ".csv";
        Path csv = CsvExporter.exportManagementReportCsv(
                "=SUM(A1:A2)",
                List.of("Metric", "@Formula"),
                List.of(new String[]{"+cmd", "-1+1"}, new String[]{"\tTab", "Normal"}),
                csvName);
        try {
            assertTrue(Files.exists(csv));
            String content = Files.readString(csv, StandardCharsets.UTF_8);
            assertTrue(content.contains("'=SUM(A1:A2)"));
            assertTrue(content.contains("'@Formula"));
            assertTrue(content.contains("'+cmd"));
            assertTrue(content.contains("'-1+1"));
            assertTrue(content.contains("'\tTab"));
            Set<PosixFilePermission> perms = Files.getPosixFilePermissions(csv);
            assertFalse(perms.contains(PosixFilePermission.OTHERS_READ));
            assertFalse(perms.contains(PosixFilePermission.GROUP_READ));
        } finally {
            Files.deleteIfExists(csv);
        }

        assertThrows(HmsException.class, () ->
                CsvExporter.exportManagementReportCsv("Title", List.of("A"), List.of(), "../escape.csv"));
        assertThrows(HmsException.class, () ->
                PdfReceiptGenerator.generateManagementReportPdf("Title", "2026-12", "admin", List.of("x"), "../../bad.pdf"));

        String pdfName = "test_p20_" + stamp + ".pdf";
        Path pdf = PdfReceiptGenerator.generateManagementReportPdf(
                "Executive Summary", "2026-12-01 to 2026-12-04", "admin",
                List.of("Net Collections: INR 1000.00"), pdfName);
        try {
            assertTrue(Files.exists(pdf));
            assertTrue(Files.size(pdf) > 0);
            Set<PosixFilePermission> perms = Files.getPosixFilePermissions(pdf);
            assertFalse(perms.contains(PosixFilePermission.OTHERS_READ));
            assertFalse(perms.contains(PosixFilePermission.GROUP_READ));
        } finally {
            Files.deleteIfExists(pdf);
        }
    }
}
