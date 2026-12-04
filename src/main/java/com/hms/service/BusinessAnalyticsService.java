package com.hms.service;

import com.hms.model.AuditAction;
import com.hms.model.AuditOutcome;
import com.hms.model.CashFlowSummary;
import com.hms.model.OwnerDashboardSummary;
import com.hms.model.ProfitabilitySummary;
import com.hms.model.ReconciliationReport;
import com.hms.model.User;
import com.hms.repository.AuditRepository;
import com.hms.repository.BusinessAnalyticsRepository;
import com.hms.security.Permission;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

/**
 * Business Intelligence & Owner Reporting service enforcing executive RBAC,
 * date-range validation, and audit logging.
 */
public class BusinessAnalyticsService {

    private final BusinessAnalyticsRepository repository;
    private final AuthService authService;
    private final AuditService auditService;

    public BusinessAnalyticsService(
            BusinessAnalyticsRepository repository,
            AuthService authService,
            AuditRepository auditRepository) {
        this.repository = repository;
        this.authService = authService;
        this.auditService = auditRepository == null ? null : new AuditService(auditRepository);
    }

    public static void validateDateRange(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("From date and To date are required.");
        }
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("From date cannot be after To date.");
        }
    }

    public OwnerDashboardSummary getOwnerDashboard(LocalDate from, LocalDate to) throws SQLException {
        User actor = requirePermissionIfConfigured(Permission.VIEW_EXECUTIVE_DASHBOARD);
        validateDateRange(from, to);
        OwnerDashboardSummary summary = repository.getOwnerDashboard(from, to);
        recordAudit(actor, AuditAction.EXECUTIVE_REPORT_ACCESSED, "OWNER_DASHBOARD", "0",
                "Viewed Owner Dashboard for " + from + " to " + to);
        return summary;
    }

    public CashFlowSummary getCashFlowSummary(LocalDate from, LocalDate to) throws SQLException {
        User actor = requirePermissionIfConfigured(Permission.VIEW_EXECUTIVE_FINANCIALS);
        validateDateRange(from, to);
        CashFlowSummary summary = repository.getCashFlowSummary(from, to);
        recordAudit(actor, AuditAction.EXECUTIVE_REPORT_ACCESSED, "CASH_FLOW", "0",
                "Viewed Cash Flow for " + from + " to " + to);
        return summary;
    }

    public ProfitabilitySummary getProfitabilitySummary(LocalDate from, LocalDate to) throws SQLException {
        User actor = requirePermissionIfConfigured(Permission.VIEW_EXECUTIVE_FINANCIALS);
        validateDateRange(from, to);
        ProfitabilitySummary summary = repository.getProfitabilitySummary(from, to);
        recordAudit(actor, AuditAction.EXECUTIVE_REPORT_ACCESSED, "PROFITABILITY", "0",
                "Viewed Profitability Summary for " + from + " to " + to);
        return summary;
    }

    public List<String[]> getRevenueByChannel(LocalDate from, LocalDate to) throws SQLException {
        requirePermissionIfConfigured(Permission.VIEW_EXECUTIVE_FINANCIALS);
        validateDateRange(from, to);
        return repository.getRevenueByChannel(from, to);
    }

    public List<String[]> getReceivablesAging() throws SQLException {
        requirePermissionIfConfigured(Permission.VIEW_EXECUTIVE_FINANCIALS);
        return repository.getReceivablesAging();
    }

    public List<String[]> getDepartmentPerformance(LocalDate from, LocalDate to) throws SQLException {
        requirePermissionIfConfigured(Permission.VIEW_EXECUTIVE_DASHBOARD);
        validateDateRange(from, to);
        return repository.getDepartmentPerformance(from, to);
    }

    public List<String[]> getDoctorPerformance(LocalDate from, LocalDate to) throws SQLException {
        requirePermissionIfConfigured(Permission.VIEW_EXECUTIVE_DASHBOARD);
        validateDateRange(from, to);
        return repository.getDoctorPerformance(from, to);
    }

    public List<String[]> getIpdAnalytics(LocalDate from, LocalDate to) throws SQLException {
        requirePermissionIfConfigured(Permission.VIEW_EXECUTIVE_DASHBOARD);
        validateDateRange(from, to);
        return repository.getIpdAnalytics(from, to);
    }

    public List<String[]> getLabAnalytics(LocalDate from, LocalDate to) throws SQLException {
        requirePermissionIfConfigured(Permission.VIEW_EXECUTIVE_DASHBOARD);
        validateDateRange(from, to);
        return repository.getLabAnalytics(from, to);
    }

    public ReconciliationReport runCrossModuleReconciliation() throws SQLException {
        User actor = requirePermissionIfConfigured(Permission.RUN_RECONCILIATION);
        ReconciliationReport report = repository.runCrossModuleReconciliation();
        recordAudit(actor, AuditAction.EXECUTIVE_REPORT_ACCESSED, "RECONCILIATION", "0",
                "Executed cross-module reconciliation; discrepancies=" + report.discrepancies().size());
        return report;
    }

    private User requirePermissionIfConfigured(Permission permission) {
        if (authService == null) {
            return null;
        }
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }

    private void recordAudit(User actor, AuditAction action, String targetType, String targetId, String details) {
        if (auditService != null && actor != null) {
            auditService.record(actor, action, targetType, targetId, AuditOutcome.SUCCESS, details);
        }
    }
}
