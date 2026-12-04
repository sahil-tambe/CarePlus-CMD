package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.*;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class ExpenseBudgetRepository {

    public List<ExpenseCategory> findCategories(int branchId, boolean includeInactive) {
        String sql = includeInactive
                ? "SELECT * FROM expense_categories WHERE branch_id = ? ORDER BY category_name"
                : "SELECT * FROM expense_categories WHERE branch_id = ? AND is_active = TRUE ORDER BY category_name";
        List<ExpenseCategory> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapCategory(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load expense categories.", e);
        }
    }

    public ExpenseCategory createCategory(ExpenseCategory c, User actor, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO expense_categories (branch_id, category_code, category_name, accounting_class, description, is_active)
                VALUES (?, ?, ?, ?, ?, TRUE)
                RETURNING category_id, created_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, c.getBranchId());
                    ps.setString(2, c.getCategoryCode().trim().toUpperCase());
                    ps.setString(3, c.getCategoryName().trim());
                    ps.setString(4, c.getAccountingClass().trim().toUpperCase());
                    ps.setString(5, c.getDescription());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            c.setCategoryId(rs.getInt("category_id"));
                            c.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                            c.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }
                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, c.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.EXPENSE_CATEGORY_CREATED.name(), "EXPENSE_CATEGORY", c.getCategoryCode(),
                            AuditOutcome.SUCCESS, "name=" + c.getCategoryName());
                }
                conn.commit();
                return c;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                if (e instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                    throw new ValidationException("Duplicate expense category code or name.");
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to create expense category.", e);
        }
    }

    public HospitalExpense createExpense(HospitalExpense exp, User actor, AuditRepository auditRepo) {
        String expNo = "EXP-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        exp.setExpenseNo(expNo);
        exp.setTotalAmount(exp.getAmount().add(exp.getTaxAmount()));

        String sql = """
                INSERT INTO hospital_expenses (
                    branch_id, expense_no, category_id, department_id, vendor_name, description,
                    expense_date, amount, tax_amount, total_amount, paid_amount, status,
                    supporting_doc_ref, recorded_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0.00, ?, ?, ?)
                RETURNING expense_id, created_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, exp.getBranchId());
                    ps.setString(2, expNo);
                    ps.setInt(3, exp.getCategoryId());
                    if (exp.getDepartmentId() == null) ps.setNull(4, Types.INTEGER); else ps.setInt(4, exp.getDepartmentId());
                    ps.setString(5, exp.getVendorName());
                    ps.setString(6, exp.getDescription());
                    ps.setDate(7, java.sql.Date.valueOf(exp.getExpenseDate()));
                    ps.setBigDecimal(8, exp.getAmount());
                    ps.setBigDecimal(9, exp.getTaxAmount());
                    ps.setBigDecimal(10, exp.getTotalAmount());
                    ps.setString(11, exp.getStatus());
                    ps.setString(12, exp.getSupportingDocRef());
                    ps.setInt(13, actor.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            exp.setExpenseId(rs.getInt("expense_id"));
                            exp.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                            exp.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }
                if (auditRepo != null) {
                    auditRepo.insert(conn, exp.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.EXPENSE_CREATED.name(), "HOSPITAL_EXPENSE", expNo,
                            AuditOutcome.SUCCESS, "total=" + exp.getTotalAmount() + ",status=" + exp.getStatus());
                }
                conn.commit();
                return exp;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to record hospital expense.", e);
        }
    }

    public HospitalExpense submitForApproval(int branchId, int expenseId, User actor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                HospitalExpense exp = lockExpense(conn, branchId, expenseId);
                if (!"DRAFT".equals(exp.getStatus())) {
                    throw new ValidationException("Only DRAFT expenses can be submitted for approval.");
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE hospital_expenses SET status = 'PENDING_APPROVAL', updated_at = CURRENT_TIMESTAMP WHERE expense_id = ?")) {
                    ps.setInt(1, expenseId);
                    ps.executeUpdate();
                }
                exp.setStatus("PENDING_APPROVAL");
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.EXPENSE_SUBMITTED.name(), "HOSPITAL_EXPENSE", exp.getExpenseNo(),
                            AuditOutcome.SUCCESS, "submitted");
                }
                conn.commit();
                return exp;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to submit expense.", e);
        }
    }

    public HospitalExpense decideExpense(
            int branchId, int expenseId, User approver, boolean approve, String notes, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                HospitalExpense exp = lockExpense(conn, branchId, expenseId);
                if (!"PENDING_APPROVAL".equals(exp.getStatus())) {
                    throw new ValidationException("Only PENDING_APPROVAL expenses can be decided (current: " + exp.getStatus() + ").");
                }
                if (exp.getRecordedBy() == approver.getUserId()) {
                    throw new ValidationException("Maker-checker violation: recorder cannot approve or reject their own expense.");
                }
                String newStatus = approve ? "APPROVED" : "REJECTED";
                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE hospital_expenses
                        SET status = ?, approved_by = ?, approved_at = CURRENT_TIMESTAMP, approval_notes = ?, updated_at = CURRENT_TIMESTAMP
                        WHERE expense_id = ?
                        RETURNING approved_at
                        """)) {
                    ps.setString(1, newStatus);
                    ps.setInt(2, approver.getUserId());
                    ps.setString(3, notes);
                    ps.setInt(4, expenseId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) exp.setApprovedAt(rs.getObject("approved_at", OffsetDateTime.class));
                    }
                }
                exp.setStatus(newStatus);
                exp.setApprovedBy(approver.getUserId());
                exp.setApprovalNotes(notes);
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, approver.getUserId(), approver.getUsername(),
                            approve ? AuditAction.EXPENSE_APPROVED.name() : AuditAction.EXPENSE_REJECTED.name(),
                            "HOSPITAL_EXPENSE", exp.getExpenseNo(), AuditOutcome.SUCCESS, "notes=" + notes);
                }
                conn.commit();
                return exp;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to decide expense.", e);
        }
    }

    public ExpensePayment recordExpensePayment(
            int branchId, int expenseId, BigDecimal amount, String mode, String reference,
            User actor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                HospitalExpense exp = lockExpense(conn, branchId, expenseId);
                if (!"APPROVED".equals(exp.getStatus()) && !"PARTIALLY_PAID".equals(exp.getStatus())) {
                    throw new ValidationException("Expense must be APPROVED or PARTIALLY_PAID to record payment (current: " + exp.getStatus() + ").");
                }
                BigDecimal due = exp.getOutstandingBalance();
                if (amount.compareTo(due) > 0) {
                    throw new ValidationException("Payment amount INR " + amount + " exceeds outstanding expense obligation INR " + due);
                }

                ExpensePayment ep = new ExpensePayment();
                ep.setBranchId(branchId);
                ep.setExpenseId(expenseId);
                ep.setAmount(amount);
                ep.setPaymentMode(mode);
                ep.setPaymentReference(reference);
                ep.setPaidBy(actor.getUserId());

                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO expense_payments (branch_id, expense_id, amount, payment_date, payment_mode, payment_reference, paid_by)
                        VALUES (?, ?, ?, CURRENT_DATE, ?, ?, ?)
                        RETURNING expense_payment_id, created_at
                        """)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, expenseId);
                    ps.setBigDecimal(3, amount);
                    ps.setString(4, mode);
                    ps.setString(5, reference);
                    ps.setInt(6, actor.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            ep.setExpensePaymentId(rs.getInt("expense_payment_id"));
                            ep.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                        }
                    }
                }

                BigDecimal newPaid = exp.getPaidAmount().add(amount);
                String newStatus = newPaid.compareTo(exp.getTotalAmount()) >= 0 ? "PAID" : "PARTIALLY_PAID";
                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE hospital_expenses
                        SET paid_amount = ?, status = ?, payment_mode = ?, payment_reference = ?, updated_at = CURRENT_TIMESTAMP
                        WHERE expense_id = ?
                        """)) {
                    ps.setBigDecimal(1, newPaid);
                    ps.setString(2, newStatus);
                    ps.setString(3, mode);
                    ps.setString(4, reference);
                    ps.setInt(5, expenseId);
                    ps.executeUpdate();
                }

                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.EXPENSE_PAYMENT_RECORDED.name(), "HOSPITAL_EXPENSE", exp.getExpenseNo(),
                            AuditOutcome.SUCCESS, "amt=" + amount + ",status=" + newStatus);
                }
                conn.commit();
                return ep;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to record expense payment.", e);
        }
    }

    public HospitalExpense reverseExpense(int branchId, int expenseId, String reason, User actor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                HospitalExpense exp = lockExpense(conn, branchId, expenseId);
                if ("REVERSED".equals(exp.getStatus()) || "CANCELLED".equals(exp.getStatus())) {
                    throw new ValidationException("Expense is already reversed or cancelled.");
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE hospital_expenses SET status = 'REVERSED', approval_notes = ?, updated_at = CURRENT_TIMESTAMP WHERE expense_id = ?")) {
                    ps.setString(1, "REVERSED: " + reason);
                    ps.setInt(2, expenseId);
                    ps.executeUpdate();
                }
                exp.setStatus("REVERSED");
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.EXPENSE_REVERSED.name(), "HOSPITAL_EXPENSE", exp.getExpenseNo(),
                            AuditOutcome.SUCCESS, "reason=" + reason);
                }
                conn.commit();
                return exp;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to reverse expense.", e);
        }
    }

    public EmployeeCompensation recordCompensation(EmployeeCompensation comp, User actor, AuditRepository auditRepo) {
        BigDecimal net = comp.getBaseAmount().add(comp.getAdditionalAmount()).subtract(comp.getDeductionsAmount());
        if (net.signum() < 0) throw new ValidationException("Net payable compensation cannot be negative.");
        comp.setNetPayable(net);

        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Find SALARIES category ID
                int salaryCatId = 1;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT category_id FROM expense_categories WHERE branch_id = ? AND category_code = 'SALARIES'")) {
                    ps.setInt(1, comp.getBranchId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) salaryCatId = rs.getInt(1);
                    }
                }

                // Create linked hospital_expense so compensation is tracked without double counting
                String expNo = "EXP-COMP-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                        + UUID.randomUUID().toString().substring(0, 5).toUpperCase();
                int expId;
                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO hospital_expenses (
                            branch_id, expense_no, category_id, description, expense_date,
                            amount, tax_amount, total_amount, paid_amount, status, recorded_by
                        ) VALUES (?, ?, ?, ?, CURRENT_DATE, ?, 0.00, ?, 0.00, 'APPROVED', ?)
                        RETURNING expense_id
                        """)) {
                    ps.setInt(1, comp.getBranchId());
                    ps.setString(2, expNo);
                    ps.setInt(3, salaryCatId);
                    ps.setString(4, "Compensation expense (" + comp.getCompensationPeriod() + ") for User #" + comp.getEmployeeUserId());
                    ps.setBigDecimal(5, net);
                    ps.setBigDecimal(6, net);
                    ps.setInt(7, actor.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        expId = rs.getInt(1);
                    }
                }
                comp.setExpenseId(expId);

                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO employee_compensations (
                            branch_id, employee_user_id, compensation_period, base_amount,
                            additional_amount, deductions_amount, net_payable, expense_id,
                            payment_status, recorded_by
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?)
                        RETURNING compensation_id, created_at
                        """)) {
                    ps.setInt(1, comp.getBranchId());
                    ps.setInt(2, comp.getEmployeeUserId());
                    ps.setString(3, comp.getCompensationPeriod().trim());
                    ps.setBigDecimal(4, comp.getBaseAmount());
                    ps.setBigDecimal(5, comp.getAdditionalAmount());
                    ps.setBigDecimal(6, comp.getDeductionsAmount());
                    ps.setBigDecimal(7, net);
                    ps.setInt(8, expId);
                    ps.setInt(9, actor.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            comp.setCompensationId(rs.getInt("compensation_id"));
                            comp.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                        }
                    }
                }

                if (auditRepo != null) {
                    auditRepo.insert(conn, comp.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.COMPENSATION_EXPENSE_RECORDED.name(), "COMPENSATION",
                            String.valueOf(comp.getCompensationId()), AuditOutcome.SUCCESS,
                            "empId=" + comp.getEmployeeUserId() + ",period=" + comp.getCompensationPeriod());
                }
                conn.commit();
                return comp;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                if (e instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                    throw new ValidationException("Duplicate compensation record for this employee and period.");
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to record compensation expense.", e);
        }
    }

    public HospitalBudget saveBudget(HospitalBudget b, User actor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Deactivate previous active budget for identical dimensions if updating
                int nextVersion = 1;
                try (PreparedStatement ps = conn.prepareStatement("""
                        SELECT budget_id, version_no FROM hospital_budgets
                        WHERE branch_id = ? AND financial_period = ?
                          AND COALESCE(department_id, 0) = COALESCE(?, 0)
                          AND category_id = ? AND is_active = TRUE
                        FOR UPDATE
                        """)) {
                    ps.setInt(1, b.getBranchId());
                    ps.setString(2, b.getFinancialPeriod().trim());
                    if (b.getDepartmentId() == null) ps.setNull(3, Types.INTEGER); else ps.setInt(3, b.getDepartmentId());
                    ps.setInt(4, b.getCategoryId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            nextVersion = rs.getInt("version_no") + 1;
                            try (PreparedStatement ups = conn.prepareStatement(
                                    "UPDATE hospital_budgets SET is_active = FALSE, updated_at = CURRENT_TIMESTAMP WHERE budget_id = ?")) {
                                ups.setInt(1, rs.getInt("budget_id"));
                                ups.executeUpdate();
                            }
                        }
                    }
                }
                b.setVersionNo(nextVersion);

                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO hospital_budgets (
                            branch_id, financial_period, department_id, category_id,
                            planned_amount, approved_amount, version_no, is_active, created_by, approved_by
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, TRUE, ?, ?)
                        RETURNING budget_id, created_at, updated_at
                        """)) {
                    ps.setInt(1, b.getBranchId());
                    ps.setString(2, b.getFinancialPeriod().trim());
                    if (b.getDepartmentId() == null) ps.setNull(3, Types.INTEGER); else ps.setInt(3, b.getDepartmentId());
                    ps.setInt(4, b.getCategoryId());
                    ps.setBigDecimal(5, b.getPlannedAmount());
                    ps.setBigDecimal(6, b.getApprovedAmount());
                    ps.setInt(7, nextVersion);
                    ps.setInt(8, actor.getUserId());
                    ps.setInt(9, actor.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            b.setBudgetId(rs.getInt("budget_id"));
                            b.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                            b.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }
                if (auditRepo != null) {
                    auditRepo.insert(conn, b.getBranchId(), actor.getUserId(), actor.getUsername(),
                            nextVersion == 1 ? AuditAction.BUDGET_CREATED.name() : AuditAction.BUDGET_UPDATED.name(),
                            "HOSPITAL_BUDGET", String.valueOf(b.getBudgetId()), AuditOutcome.SUCCESS,
                            "period=" + b.getFinancialPeriod() + ",v=" + nextVersion);
                }
                conn.commit();
                return b;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to save hospital budget.", e);
        }
    }

    public List<HospitalBudget> getBudgetVariance(int branchId, String financialPeriod) {
        String sql = """
                SELECT b.*,
                       COALESCE((
                           SELECT SUM(e.total_amount)
                           FROM hospital_expenses e
                           WHERE e.branch_id = b.branch_id
                             AND e.category_id = b.category_id
                             AND (b.department_id IS NULL OR e.department_id = b.department_id)
                             AND TO_CHAR(e.expense_date, 'YYYY-MM') = b.financial_period
                             AND e.status IN ('APPROVED', 'PARTIALLY_PAID', 'PAID')
                       ), 0.00) AS actual_exp
                FROM hospital_budgets b
                WHERE b.branch_id = ? AND b.is_active = TRUE
                  AND (? IS NULL OR b.financial_period = ?)
                ORDER BY b.financial_period DESC, b.category_id
                """;
        List<HospitalBudget> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            if (financialPeriod == null || financialPeriod.isBlank()) {
                ps.setNull(2, Types.VARCHAR);
                ps.setNull(3, Types.VARCHAR);
            } else {
                ps.setString(2, financialPeriod.trim());
                ps.setString(3, financialPeriod.trim());
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    HospitalBudget b = new HospitalBudget();
                    b.setBudgetId(rs.getInt("budget_id"));
                    b.setBranchId(rs.getInt("branch_id"));
                    b.setFinancialPeriod(rs.getString("financial_period"));
                    b.setDepartmentId(rs.getObject("department_id", Integer.class));
                    b.setCategoryId(rs.getInt("category_id"));
                    b.setPlannedAmount(rs.getBigDecimal("planned_amount"));
                    b.setApprovedAmount(rs.getBigDecimal("approved_amount"));
                    b.setVersionNo(rs.getInt("version_no"));
                    b.setActive(rs.getBoolean("is_active"));
                    b.setActualExpense(rs.getBigDecimal("actual_exp"));
                    list.add(b);
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to compute budget variance.", e);
        }
    }

    public List<HospitalExpense> findExpenses(int branchId, String statusFilter) {
        String sql = statusFilter == null || statusFilter.isBlank()
                ? "SELECT * FROM hospital_expenses WHERE branch_id = ? ORDER BY expense_date DESC, expense_id DESC LIMIT 100"
                : "SELECT * FROM hospital_expenses WHERE branch_id = ? AND status = ? ORDER BY expense_date DESC, expense_id DESC LIMIT 100";
        List<HospitalExpense> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            if (statusFilter != null && !statusFilter.isBlank()) ps.setString(2, statusFilter.trim().toUpperCase());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapExpense(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load hospital expenses.", e);
        }
    }

    public List<EmployeeCompensation> findCompensations(int branchId) {
        String sql = "SELECT * FROM employee_compensations WHERE branch_id = ? ORDER BY compensation_period DESC, employee_user_id";
        List<EmployeeCompensation> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    EmployeeCompensation c = new EmployeeCompensation();
                    c.setCompensationId(rs.getInt("compensation_id"));
                    c.setBranchId(rs.getInt("branch_id"));
                    c.setEmployeeUserId(rs.getInt("employee_user_id"));
                    c.setCompensationPeriod(rs.getString("compensation_period"));
                    c.setBaseAmount(rs.getBigDecimal("base_amount"));
                    c.setAdditionalAmount(rs.getBigDecimal("additional_amount"));
                    c.setDeductionsAmount(rs.getBigDecimal("deductions_amount"));
                    c.setNetPayable(rs.getBigDecimal("net_payable"));
                    c.setExpenseId(rs.getObject("expense_id", Integer.class));
                    c.setPaymentStatus(rs.getString("payment_status"));
                    java.sql.Date pd = rs.getDate("payment_date");
                    if (pd != null) c.setPaymentDate(pd.toLocalDate());
                    c.setRecordedBy(rs.getInt("recorded_by"));
                    c.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                    list.add(c);
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load employee compensations.", e);
        }
    }

    public List<BusinessAlert> evaluateAndFetchActiveAlerts(int branchId) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            BigDecimal highRecThresh = new BigDecimal("10000.00");
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT high_receivable_threshold FROM business_alert_config WHERE branch_id = ?")) {
                ps.setInt(1, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) highRecThresh = rs.getBigDecimal(1);
                }
            }

            // Evaluate key operational/financial thresholds and deduplicate via uq_active_business_alert
            checkThresholdAlert(conn, branchId,
                    "SELECT COALESCE(SUM(GREATEST(total_amount - waived_amount - COALESCE(credit_note_amount,0) - paid_amount, 0)), 0.00) FROM invoices WHERE branch_id = ? AND status NOT IN ('CANCELLED','DRAFT')",
                    highRecThresh, "HIGH_RECEIVABLES", "HIGH_RECEIVABLES_CURRENT", "WARNING", "Outstanding patient receivables exceed threshold");

            checkCountAlert(conn, branchId,
                    "SELECT COUNT(*) FROM financial_approval_requests WHERE branch_id = ? AND status = 'PENDING'",
                    "PENDING_FIN_APPROVALS", "PENDING_FIN_APPROVALS", "INFO", "Pending financial approval requests");

            checkCountAlert(conn, branchId,
                    "SELECT COUNT(*) FROM hospital_expenses WHERE branch_id = ? AND status = 'PENDING_APPROVAL'",
                    "PENDING_EXP_APPROVALS", "PENDING_EXP_APPROVALS", "INFO", "Pending expense approval requests");

            checkCountAlert(conn, branchId,
                    "SELECT COUNT(*) FROM medicines WHERE branch_id = ? AND is_active = TRUE AND stock_qty <= reorder_level",
                    "LOW_STOCK_PHARMACY", "LOW_STOCK_PHARMACY", "WARNING", "Medicines at or below reorder level");

            List<BusinessAlert> list = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT * FROM business_alerts WHERE branch_id = ? AND status = 'ACTIVE' ORDER BY created_at DESC")) {
                ps.setInt(1, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) list.add(mapAlert(rs));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to evaluate business alerts.", e);
        }
    }

    public BusinessAlert acknowledgeAlert(int branchId, int alertId, User actor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                BusinessAlert al;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM business_alerts WHERE branch_id = ? AND alert_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, alertId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Alert not found.");
                        al = mapAlert(rs);
                    }
                }
                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE business_alerts
                        SET status = 'ACKNOWLEDGED', acknowledged_by = ?, acknowledged_at = CURRENT_TIMESTAMP
                        WHERE alert_id = ?
                        RETURNING acknowledged_at
                        """)) {
                    ps.setInt(1, actor.getUserId());
                    ps.setInt(2, alertId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) al.setAcknowledgedAt(rs.getObject("acknowledged_at", OffsetDateTime.class));
                    }
                }
                al.setStatus("ACKNOWLEDGED");
                al.setAcknowledgedBy(actor.getUserId());
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.BUSINESS_ALERT_ACKNOWLEDGED.name(), "BUSINESS_ALERT", String.valueOf(alertId),
                            AuditOutcome.SUCCESS, al.getAlertType());
                }
                conn.commit();
                return al;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to acknowledge alert.", e);
        }
    }

    private void checkThresholdAlert(Connection conn, int branchId, String sql, BigDecimal threshold,
                                     String type, String key, String sev, String msg) throws SQLException {
        BigDecimal val = BigDecimal.ZERO;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) val = rs.getBigDecimal(1);
            }
        }
        if (val.compareTo(threshold) > 0) {
            insertAlertIfAbsent(conn, branchId, type, key, sev, msg, "INR " + val);
        }
    }

    private void checkCountAlert(Connection conn, int branchId, String sql,
                                 String type, String key, String sev, String msg) throws SQLException {
        long cnt = 0;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) cnt = rs.getLong(1);
            }
        }
        if (cnt > 0) {
            insertAlertIfAbsent(conn, branchId, type, key, sev, msg, String.valueOf(cnt));
        }
    }

    private void insertAlertIfAbsent(Connection conn, int branchId, String type, String key,
                                     String sev, String msg, String metricVal) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO business_alerts (branch_id, alert_type, alert_key, severity, message, metric_value, status)
                VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE')
                ON CONFLICT DO NOTHING
                """)) {
            ps.setInt(1, branchId);
            ps.setString(2, type);
            ps.setString(3, key);
            ps.setString(4, sev);
            ps.setString(5, msg);
            ps.setString(6, metricVal);
            ps.executeUpdate();
        }
    }

    private HospitalExpense lockExpense(Connection conn, int branchId, int expenseId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT * FROM hospital_expenses WHERE branch_id = ? AND expense_id = ? FOR UPDATE")) {
            ps.setInt(1, branchId);
            ps.setInt(2, expenseId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new ResourceNotFoundException("Expense not found: " + expenseId);
                return mapExpense(rs);
            }
        }
    }

    private ExpenseCategory mapCategory(ResultSet rs) throws SQLException {
        ExpenseCategory c = new ExpenseCategory();
        c.setCategoryId(rs.getInt("category_id"));
        c.setBranchId(rs.getInt("branch_id"));
        c.setCategoryCode(rs.getString("category_code"));
        c.setCategoryName(rs.getString("category_name"));
        c.setAccountingClass(rs.getString("accounting_class"));
        c.setDescription(rs.getString("description"));
        c.setActive(rs.getBoolean("is_active"));
        c.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        c.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return c;
    }

    private HospitalExpense mapExpense(ResultSet rs) throws SQLException {
        HospitalExpense e = new HospitalExpense();
        e.setExpenseId(rs.getInt("expense_id"));
        e.setBranchId(rs.getInt("branch_id"));
        e.setExpenseNo(rs.getString("expense_no"));
        e.setCategoryId(rs.getInt("category_id"));
        e.setDepartmentId(rs.getObject("department_id", Integer.class));
        e.setVendorName(rs.getString("vendor_name"));
        e.setDescription(rs.getString("description"));
        e.setExpenseDate(rs.getDate("expense_date").toLocalDate());
        e.setAmount(rs.getBigDecimal("amount"));
        e.setTaxAmount(rs.getBigDecimal("tax_amount"));
        e.setTotalAmount(rs.getBigDecimal("total_amount"));
        e.setPaidAmount(rs.getBigDecimal("paid_amount"));
        e.setStatus(rs.getString("status"));
        e.setPaymentMode(rs.getString("payment_mode"));
        e.setPaymentReference(rs.getString("payment_reference"));
        e.setSupportingDocRef(rs.getString("supporting_doc_ref"));
        e.setRecordedBy(rs.getInt("recorded_by"));
        e.setApprovedBy(rs.getObject("approved_by", Integer.class));
        e.setApprovedAt(rs.getObject("approved_at", OffsetDateTime.class));
        e.setApprovalNotes(rs.getString("approval_notes"));
        e.setReversedExpenseId(rs.getObject("reversed_expense_id", Integer.class));
        e.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        e.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return e;
    }

    private BusinessAlert mapAlert(ResultSet rs) throws SQLException {
        BusinessAlert a = new BusinessAlert();
        a.setAlertId(rs.getInt("alert_id"));
        a.setBranchId(rs.getInt("branch_id"));
        a.setAlertType(rs.getString("alert_type"));
        a.setAlertKey(rs.getString("alert_key"));
        a.setSeverity(rs.getString("severity"));
        a.setMessage(rs.getString("message"));
        a.setMetricValue(rs.getString("metric_value"));
        a.setStatus(rs.getString("status"));
        a.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        a.setAcknowledgedBy(rs.getObject("acknowledged_by", Integer.class));
        a.setAcknowledgedAt(rs.getObject("acknowledged_at", OffsetDateTime.class));
        return a;
    }
}
