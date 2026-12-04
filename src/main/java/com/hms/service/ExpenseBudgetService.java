package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AuditRepository;
import com.hms.repository.ExpenseBudgetRepository;
import com.hms.security.Permission;

import java.math.BigDecimal;
import java.util.List;

public class ExpenseBudgetService {

    private final ExpenseBudgetRepository repository;
    private final AuthService authService;
    private final AuditRepository auditRepository;

    public ExpenseBudgetService(
            ExpenseBudgetRepository repository,
            AuthService authService,
            AuditRepository auditRepository) {
        this.repository = repository;
        this.authService = authService;
        this.auditRepository = auditRepository;
    }

    public List<ExpenseCategory> getCategories(boolean includeInactive) {
        User actor = requirePermissionIfConfigured(Permission.CREATE_EXPENSE);
        return repository.findCategories(actor == null ? 1 : actor.getBranchId(), includeInactive);
    }

    public ExpenseCategory createCategory(ExpenseCategory c) {
        User actor = requirePermissionIfConfigured(Permission.APPROVE_EXPENSE);
        if (c == null || c.getCategoryCode() == null || c.getCategoryCode().isBlank()
                || c.getCategoryName() == null || c.getCategoryName().isBlank()) {
            throw new ValidationException("Category code and name are required.");
        }
        c.setBranchId(actor == null ? 1 : actor.getBranchId());
        return repository.createCategory(c, actor, auditRepository);
    }

    public HospitalExpense createDraftExpense(HospitalExpense exp) {
        User actor = requirePermissionIfConfigured(Permission.CREATE_EXPENSE);
        if (exp == null || exp.getCategoryId() <= 0) throw new ValidationException("Valid expense category is required.");
        if (exp.getDescription() == null || exp.getDescription().isBlank()) {
            throw new ValidationException("Expense description is required.");
        }
        if (exp.getAmount() == null || exp.getAmount().signum() < 0) {
            throw new ValidationException("Expense amount cannot be negative.");
        }
        if (exp.getTaxAmount() == null) exp.setTaxAmount(BigDecimal.ZERO);
        if (exp.getTaxAmount().signum() < 0) throw new ValidationException("Tax amount cannot be negative.");
        exp.setAmount(BillingRules.money(exp.getAmount()));
        exp.setTaxAmount(BillingRules.money(exp.getTaxAmount()));
        exp.setStatus("DRAFT");
        exp.setBranchId(actor == null ? 1 : actor.getBranchId());
        return repository.createExpense(exp, actor, auditRepository);
    }

    public HospitalExpense submitExpense(int expenseId) {
        User actor = requirePermissionIfConfigured(Permission.CREATE_EXPENSE);
        return repository.submitForApproval(actor == null ? 1 : actor.getBranchId(), expenseId, actor, auditRepository);
    }

    public HospitalExpense approveExpense(int expenseId, String notes) {
        User approver = requirePermissionIfConfigured(Permission.APPROVE_EXPENSE);
        return repository.decideExpense(actorBranch(approver), expenseId, approver, true, notes, auditRepository);
    }

    public HospitalExpense rejectExpense(int expenseId, String notes) {
        User approver = requirePermissionIfConfigured(Permission.APPROVE_EXPENSE);
        if (notes == null || notes.isBlank()) throw new ValidationException("Rejection reason is required.");
        return repository.decideExpense(actorBranch(approver), expenseId, approver, false, notes, auditRepository);
    }

    public ExpensePayment recordExpensePayment(int expenseId, BigDecimal amount, String mode, String reference) {
        User actor = requirePermissionIfConfigured(Permission.RECORD_EXPENSE_PAYMENT);
        if (amount == null || amount.signum() <= 0) throw new ValidationException("Payment amount must be positive.");
        if (mode == null || mode.isBlank()) throw new ValidationException("Payment mode is required.");
        return repository.recordExpensePayment(
                actorBranch(actor), expenseId, BillingRules.money(amount),
                mode.trim().toUpperCase(), reference, actor, auditRepository);
    }

    public HospitalExpense reverseExpense(int expenseId, String reason) {
        User actor = requirePermissionIfConfigured(Permission.APPROVE_EXPENSE);
        if (reason == null || reason.isBlank()) throw new ValidationException("Reversal reason is required.");
        return repository.reverseExpense(actorBranch(actor), expenseId, reason.trim(), actor, auditRepository);
    }

    public EmployeeCompensation recordCompensation(EmployeeCompensation comp) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_COMPENSATION_EXPENSE);
        if (comp == null || comp.getEmployeeUserId() <= 0) throw new ValidationException("Valid employee user ID is required.");
        if (comp.getCompensationPeriod() == null || comp.getCompensationPeriod().isBlank()) {
            throw new ValidationException("Compensation period (e.g. 2026-12) is required.");
        }
        comp.setBaseAmount(BillingRules.money(comp.getBaseAmount()));
        comp.setAdditionalAmount(BillingRules.money(comp.getAdditionalAmount() == null ? BigDecimal.ZERO : comp.getAdditionalAmount()));
        comp.setDeductionsAmount(BillingRules.money(comp.getDeductionsAmount() == null ? BigDecimal.ZERO : comp.getDeductionsAmount()));
        comp.setBranchId(actorBranch(actor));
        return repository.recordCompensation(comp, actor, auditRepository);
    }

    public List<EmployeeCompensation> getCompensations() {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_COMPENSATION_EXPENSE);
        return repository.findCompensations(actorBranch(actor));
    }

    public HospitalBudget saveBudget(HospitalBudget b) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_BUDGETS);
        if (b == null || b.getFinancialPeriod() == null || b.getFinancialPeriod().isBlank() || b.getCategoryId() <= 0) {
            throw new ValidationException("Financial period and expense category are required.");
        }
        b.setPlannedAmount(BillingRules.money(b.getPlannedAmount()));
        b.setApprovedAmount(BillingRules.money(b.getApprovedAmount()));
        b.setBranchId(actorBranch(actor));
        return repository.saveBudget(b, actor, auditRepository);
    }

    public List<HospitalBudget> getBudgetVariance(String period) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_BUDGETS);
        return repository.getBudgetVariance(actorBranch(actor), period);
    }

    public List<HospitalExpense> getExpenses(String statusFilter) {
        User actor = requirePermissionIfConfigured(Permission.CREATE_EXPENSE);
        return repository.findExpenses(actorBranch(actor), statusFilter);
    }

    public List<BusinessAlert> getActiveAlerts() {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_BUSINESS_ALERTS);
        return repository.evaluateAndFetchActiveAlerts(actorBranch(actor));
    }

    public BusinessAlert acknowledgeAlert(int alertId) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_BUSINESS_ALERTS);
        return repository.acknowledgeAlert(actorBranch(actor), alertId, actor, auditRepository);
    }

    private int actorBranch(User actor) {
        return actor == null ? 1 : actor.getBranchId();
    }

    private User requirePermissionIfConfigured(Permission permission) {
        if (authService == null) return null;
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }
}
