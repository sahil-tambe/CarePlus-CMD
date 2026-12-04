package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.service.BillingRules;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class FinancialApprovalRepository {

    public Optional<DiscountPolicy> findDefaultPolicy(int branchId) {
        String sql = """
                SELECT * FROM discount_policies
                WHERE branch_id = ? AND is_active = TRUE
                ORDER BY policy_id ASC
                LIMIT 1
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapPolicy(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to fetch discount policy.", e);
        }
    }

    public List<DiscountPolicy> findAllPolicies(int branchId) {
        String sql = "SELECT * FROM discount_policies WHERE branch_id = ? ORDER BY policy_id";
        List<DiscountPolicy> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapPolicy(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to list discount policies.", e);
        }
    }

    public DiscountPolicy savePolicy(DiscountPolicy policy, User admin, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO discount_policies (
                    branch_id, policy_name, max_auto_percent, max_approval_percent,
                    max_fixed_amount, allow_waiver, service_category, department_id,
                    is_active, updated_by, created_at, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, TRUE, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                ON CONFLICT (branch_id, UPPER(policy_name)) DO UPDATE
                SET max_auto_percent = EXCLUDED.max_auto_percent,
                    max_approval_percent = EXCLUDED.max_approval_percent,
                    max_fixed_amount = EXCLUDED.max_fixed_amount,
                    allow_waiver = EXCLUDED.allow_waiver,
                    updated_by = EXCLUDED.updated_by,
                    updated_at = CURRENT_TIMESTAMP
                RETURNING policy_id, created_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, policy.getBranchId());
                    ps.setString(2, policy.getPolicyName());
                    ps.setBigDecimal(3, policy.getMaxAutoPercent());
                    ps.setBigDecimal(4, policy.getMaxApprovalPercent());
                    ps.setBigDecimal(5, policy.getMaxFixedAmount());
                    ps.setBoolean(6, policy.isAllowWaiver());
                    if (policy.getServiceCategory() == null) ps.setNull(7, Types.VARCHAR);
                    else ps.setString(7, policy.getServiceCategory());
                    if (policy.getDepartmentId() == null) ps.setNull(8, Types.INTEGER);
                    else ps.setInt(8, policy.getDepartmentId());
                    if (admin == null) ps.setNull(9, Types.INTEGER);
                    else ps.setInt(9, admin.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            policy.setPolicyId(rs.getInt("policy_id"));
                            policy.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                            policy.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }
                if (admin != null && auditRepo != null) {
                    auditRepo.insert(conn, admin.getBranchId(), admin.getUserId(), admin.getUsername(),
                            AuditAction.FINANCIAL_ADJUSTMENT_REQUESTED.name(), "DISCOUNT_POLICY",
                            String.valueOf(policy.getPolicyId()), AuditOutcome.SUCCESS,
                            "policy=" + policy.getPolicyName());
                }
                conn.commit();
                return policy;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to save discount policy.", e);
        }
    }

    public FinancialApprovalRequest createRequest(
            FinancialApprovalRequest req, User actor, AuditAction auditAction, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO financial_approval_requests (
                    branch_id, request_type, invoice_id, payment_id, requested_amount,
                    discount_percent, target_snapshot_amount, reason, requested_by,
                    requested_at, expires_at, status, version
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + INTERVAL '7 days', 'PENDING', 1)
                RETURNING request_id, requested_at, expires_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, req.getBranchId());
                    ps.setString(2, req.getRequestType().name());
                    ps.setInt(3, req.getInvoiceId());
                    if (req.getPaymentId() == null) ps.setNull(4, Types.INTEGER);
                    else ps.setInt(4, req.getPaymentId());
                    ps.setBigDecimal(5, req.getRequestedAmount());
                    if (req.getDiscountPercent() == null) ps.setNull(6, Types.DECIMAL);
                    else ps.setBigDecimal(6, req.getDiscountPercent());
                    ps.setBigDecimal(7, req.getTargetSnapshotAmount());
                    ps.setString(8, req.getReason());
                    ps.setInt(9, req.getRequestedBy());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            req.setRequestId(rs.getInt("request_id"));
                            req.setRequestedAt(rs.getObject("requested_at", OffsetDateTime.class));
                            req.setExpiresAt(rs.getObject("expires_at", OffsetDateTime.class));
                        }
                    }
                }
                if (actor != null && auditRepo != null && auditAction != null) {
                    auditRepo.insert(conn, actor.getBranchId(), actor.getUserId(), actor.getUsername(),
                            auditAction.name(), "APPROVAL_REQUEST", String.valueOf(req.getRequestId()),
                            AuditOutcome.SUCCESS, "amount=" + req.getRequestedAmount());
                }
                conn.commit();
                return req;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to create financial approval request.", e);
        }
    }

    public List<FinancialApprovalRequest> findPending(int branchId) {
        String sql = """
                SELECT * FROM financial_approval_requests
                WHERE branch_id = ? AND status = 'PENDING'
                ORDER BY requested_at ASC
                LIMIT 100
                """;
        return queryRequests(sql, branchId, null);
    }

    public List<FinancialApprovalRequest> findByRequester(int branchId, int userId) {
        String sql = """
                SELECT * FROM financial_approval_requests
                WHERE branch_id = ? AND requested_by = ?
                ORDER BY requested_at DESC
                LIMIT 50
                """;
        return queryRequests(sql, branchId, userId);
    }

    public Optional<FinancialApprovalRequest> findRequestById(int branchId, int requestId) {
        String sql = "SELECT * FROM financial_approval_requests WHERE branch_id = ? AND request_id = ?";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, requestId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRequest(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load approval request.", e);
        }
    }

    public FinancialApprovalRequest decideRequest(
            int branchId, int requestId, User approver, boolean approve, String notes, AuditRepository auditRepo) {
        String lockSql = "SELECT * FROM financial_approval_requests WHERE branch_id = ? AND request_id = ? FOR UPDATE";
        String updateSql = """
                UPDATE financial_approval_requests
                SET status = ?, decided_by = ?, decided_at = CURRENT_TIMESTAMP,
                    decision_notes = ?, version = version + 1
                WHERE branch_id = ? AND request_id = ? AND version = ?
                RETURNING decided_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                FinancialApprovalRequest req;
                try (PreparedStatement ps = conn.prepareStatement(lockSql)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, requestId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ValidationException("Approval request not found.");
                        req = mapRequest(rs);
                    }
                }
                if (req.getStatus() != ApprovalStatus.PENDING) {
                    throw new ValidationException("Request is already " + req.getStatus() + ".");
                }
                if (req.getExpiresAt() != null && req.getExpiresAt().isBefore(OffsetDateTime.now())) {
                    markExpired(conn, branchId, requestId);
                    conn.commit();
                    throw new ValidationException("Approval request has expired.");
                }
                if (req.getRequestedBy() == approver.getUserId()) {
                    throw new ValidationException("Separation of duties: you cannot approve or reject your own request.");
                }

                ApprovalStatus nextStatus = approve ? ApprovalStatus.APPROVED : ApprovalStatus.REJECTED;
                try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                    ps.setString(1, nextStatus.name());
                    ps.setInt(2, approver.getUserId());
                    ps.setString(3, notes == null || notes.isBlank() ? null : notes.trim());
                    ps.setInt(4, branchId);
                    ps.setInt(5, requestId);
                    ps.setInt(6, req.getVersion());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new ValidationException("Request was modified concurrently.");
                        }
                        req.setDecidedAt(rs.getObject("decided_at", OffsetDateTime.class));
                    }
                }
                req.setStatus(nextStatus);
                req.setDecidedBy(approver.getUserId());
                req.setDecisionNotes(notes);
                req.setVersion(req.getVersion() + 1);

                AuditAction action = switch (req.getRequestType()) {
                    case DISCOUNT -> approve ? AuditAction.DISCOUNT_APPROVED : AuditAction.DISCOUNT_REJECTED;
                    case REFUND -> approve ? AuditAction.REFUND_APPROVED : AuditAction.REFUND_REJECTED;
                    default -> approve ? AuditAction.FINANCIAL_ADJUSTMENT_EXECUTED : AuditAction.ACCESS_DENIED;
                };
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, approver.getUserId(), approver.getUsername(),
                            action.name(), "APPROVAL_REQUEST", String.valueOf(requestId),
                            AuditOutcome.SUCCESS, "decision=" + nextStatus);
                }
                conn.commit();
                return req;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to record approval decision.", e);
        }
    }

    public FinancialApprovalRequest executeApprovedRequest(
            int branchId, int requestId, User executor, String externalRef, AuditRepository auditRepo) {
        String lockReqSql = "SELECT * FROM financial_approval_requests WHERE branch_id = ? AND request_id = ? FOR UPDATE";
        String lockInvSql = "SELECT * FROM invoices WHERE branch_id = ? AND invoice_id = ? FOR UPDATE";

        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                FinancialApprovalRequest req;
                try (PreparedStatement ps = conn.prepareStatement(lockReqSql)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, requestId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ValidationException("Approval request not found.");
                        req = mapRequest(rs);
                    }
                }
                if (req.getStatus() != ApprovalStatus.APPROVED) {
                    throw new ValidationException("Only APPROVED requests can be executed (current: " + req.getStatus() + ").");
                }
                if (req.getExpiresAt() != null && req.getExpiresAt().isBefore(OffsetDateTime.now())) {
                    markExpired(conn, branchId, requestId);
                    conn.commit();
                    throw new ValidationException("Approval request has expired and cannot be executed.");
                }

                BigDecimal invSubtotal, invDiscount, invTax, invWaived, invCreditNote, invTotal, invPaid;
                String invNo, invStatus;
                try (PreparedStatement ps = conn.prepareStatement(lockInvSql)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, req.getInvoiceId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ValidationException("Target invoice not found.");
                        invNo = rs.getString("invoice_no");
                        invSubtotal = rs.getBigDecimal("subtotal");
                        invDiscount = rs.getBigDecimal("discount");
                        invTax = rs.getBigDecimal("tax_amount");
                        invWaived = rs.getBigDecimal("waived_amount");
                        invCreditNote = rs.getBigDecimal("credit_note_amount");
                        invTotal = rs.getBigDecimal("total_amount");
                        invPaid = rs.getBigDecimal("paid_amount");
                        invStatus = rs.getString("status");
                    }
                }

                if ("CANCELLED".equals(invStatus) || "DRAFT".equals(invStatus)) {
                    throw new ValidationException("Cannot execute financial adjustment on a " + invStatus + " invoice.");
                }
                if (invTotal.compareTo(req.getTargetSnapshotAmount()) != 0) {
                    throw new ValidationException("Invoice total changed after approval; re-approval is required.");
                }

                switch (req.getRequestType()) {
                    case DISCOUNT -> executeDiscount(conn, req, invSubtotal, invDiscount, invTax, invWaived, invCreditNote, invPaid, executor, auditRepo);
                    case INVOICE_WAIVER -> executeWaiver(conn, req, invTotal, invWaived, invCreditNote, invPaid, executor, auditRepo);
                    case INVOICE_CANCELLATION -> executeCancellation(conn, req, invNo, invPaid, executor, auditRepo);
                    case FINANCIAL_ADJUSTMENT -> executeCreditNote(conn, req, invTotal, invWaived, invCreditNote, invPaid, executor, auditRepo);
                    case REFUND -> executeRefund(conn, branchId, req, externalRef, executor, auditRepo);
                }

                String markExecSql = """
                        UPDATE financial_approval_requests
                        SET status = 'EXECUTED', executed_by = ?, executed_at = CURRENT_TIMESTAMP, version = version + 1
                        WHERE branch_id = ? AND request_id = ? AND version = ?
                        RETURNING executed_at
                        """;
                try (PreparedStatement ps = conn.prepareStatement(markExecSql)) {
                    ps.setInt(1, executor.getUserId());
                    ps.setInt(2, branchId);
                    ps.setInt(3, requestId);
                    ps.setInt(4, req.getVersion());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ValidationException("Concurrent execution conflict.");
                        req.setExecutedAt(rs.getObject("executed_at", OffsetDateTime.class));
                    }
                }
                req.setStatus(ApprovalStatus.EXECUTED);
                req.setExecutedBy(executor.getUserId());
                req.setVersion(req.getVersion() + 1);

                conn.commit();
                return req;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to execute approved financial request.", e);
        }
    }

    private void executeDiscount(
            Connection conn, FinancialApprovalRequest req,
            BigDecimal subtotal, BigDecimal existingDiscount, BigDecimal tax,
            BigDecimal waived, BigDecimal creditNote, BigDecimal paid,
            User executor, AuditRepository auditRepo) throws SQLException {
        BigDecimal newDiscount = BillingRules.money(existingDiscount.add(req.getRequestedAmount()));
        if (newDiscount.compareTo(subtotal) > 0) {
            throw new ValidationException("Discount exceeds invoice subtotal.");
        }
        BigDecimal newTotal = subtotal.subtract(newDiscount).add(tax);
        BigDecimal remainingDue = newTotal.subtract(waived).subtract(creditNote).subtract(paid);
        if (remainingDue.signum() < 0) {
            throw new ValidationException("Discount would make paid balance exceed total; process a refund instead.");
        }
        String newStatus = remainingDue.signum() == 0
                ? (paid.signum() > 0 ? "PAID" : "WAIVED")
                : (paid.signum() > 0 ? "PARTIAL" : "UNPAID");

        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE invoices SET discount = ?, total_amount = ?, status = ? WHERE invoice_id = ?")) {
            ps.setBigDecimal(1, newDiscount);
            ps.setBigDecimal(2, newTotal);
            ps.setString(3, newStatus);
            ps.setInt(4, req.getInvoiceId());
            ps.executeUpdate();
        }
        if (auditRepo != null) {
            auditRepo.insert(conn, req.getBranchId(), executor.getUserId(), executor.getUsername(),
                    AuditAction.DISCOUNT_APPLIED.name(), "INVOICE", String.valueOf(req.getInvoiceId()),
                    AuditOutcome.SUCCESS, "reqId=" + req.getRequestId() + ",discount=" + req.getRequestedAmount());
        }
    }

    private void executeWaiver(
            Connection conn, FinancialApprovalRequest req,
            BigDecimal total, BigDecimal existingWaived, BigDecimal creditNote, BigDecimal paid,
            User executor, AuditRepository auditRepo) throws SQLException {
        BigDecimal newWaived = BillingRules.money(existingWaived.add(req.getRequestedAmount()));
        BigDecimal remainingDue = total.subtract(newWaived).subtract(creditNote).subtract(paid);
        if (remainingDue.signum() < 0) {
            throw new ValidationException("Waiver exceeds remaining unpaid balance.");
        }
        String newStatus = remainingDue.signum() == 0 ? "WAIVED" : (paid.signum() > 0 ? "PARTIAL" : "UNPAID");
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE invoices SET waived_amount = ?, status = ? WHERE invoice_id = ?")) {
            ps.setBigDecimal(1, newWaived);
            ps.setString(2, newStatus);
            ps.setInt(3, req.getInvoiceId());
            ps.executeUpdate();
        }
        if (auditRepo != null) {
            auditRepo.insert(conn, req.getBranchId(), executor.getUserId(), executor.getUsername(),
                    AuditAction.INVOICE_WAIVED.name(), "INVOICE", String.valueOf(req.getInvoiceId()),
                    AuditOutcome.SUCCESS, "reqId=" + req.getRequestId() + ",waived=" + req.getRequestedAmount());
        }
    }

    private void executeCancellation(
            Connection conn, FinancialApprovalRequest req, String invNo, BigDecimal paid,
            User executor, AuditRepository auditRepo) throws SQLException {
        if (paid.signum() > 0) {
            throw new ValidationException("Cannot cancel a paid invoice; process full refund(s) first.");
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE invoices SET status = 'CANCELLED', cancelled_at = CURRENT_TIMESTAMP, cancelled_by = ?, cancellation_reason = ? WHERE invoice_id = ?")) {
            ps.setInt(1, executor.getUserId());
            ps.setString(2, req.getReason());
            ps.setInt(3, req.getInvoiceId());
            ps.executeUpdate();
        }
        if (auditRepo != null) {
            auditRepo.insert(conn, req.getBranchId(), executor.getUserId(), executor.getUsername(),
                    AuditAction.INVOICE_CANCELLED.name(), "INVOICE", invNo,
                    AuditOutcome.SUCCESS, "reqId=" + req.getRequestId());
        }
    }

    private void executeCreditNote(
            Connection conn, FinancialApprovalRequest req,
            BigDecimal total, BigDecimal waived, BigDecimal existingCn, BigDecimal paid,
            User executor, AuditRepository auditRepo) throws SQLException {
        BigDecimal newCn = BillingRules.money(existingCn.add(req.getRequestedAmount()));
        BigDecimal remainingDue = total.subtract(waived).subtract(newCn).subtract(paid);
        if (remainingDue.signum() < 0) {
            throw new ValidationException("Credit note exceeds remaining unpaid balance; issue a refund instead.");
        }
        String cnNo = "CN-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO credit_notes (branch_id, credit_note_no, invoice_id, approval_request_id, amount, reason, created_by, status) VALUES (?, ?, ?, ?, ?, ?, ?, 'ISSUED')")) {
            ps.setInt(1, req.getBranchId());
            ps.setString(2, cnNo);
            ps.setInt(3, req.getInvoiceId());
            ps.setInt(4, req.getRequestId());
            ps.setBigDecimal(5, req.getRequestedAmount());
            ps.setString(6, req.getReason());
            ps.setInt(7, executor.getUserId());
            ps.executeUpdate();
        }
        String newStatus = remainingDue.signum() == 0
                ? (paid.signum() > 0 ? "PAID" : "WAIVED")
                : (paid.signum() > 0 ? "PARTIAL" : "UNPAID");
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE invoices SET credit_note_amount = ?, status = ? WHERE invoice_id = ?")) {
            ps.setBigDecimal(1, newCn);
            ps.setString(2, newStatus);
            ps.setInt(3, req.getInvoiceId());
            ps.executeUpdate();
        }
        if (auditRepo != null) {
            auditRepo.insert(conn, req.getBranchId(), executor.getUserId(), executor.getUsername(),
                    AuditAction.CREDIT_NOTE_CREATED.name(), "CREDIT_NOTE", cnNo,
                    AuditOutcome.SUCCESS, "reqId=" + req.getRequestId() + ",amount=" + req.getRequestedAmount());
        }
    }

    private void executeRefund(
            Connection conn, int branchId, FinancialApprovalRequest req, String externalRef,
            User executor, AuditRepository auditRepo) throws SQLException {
        if (req.getPaymentId() == null) {
            throw new ValidationException("Refund request must reference a valid payment ID.");
        }
        BigDecimal paymentAmount;
        String paymentModeStr;
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT amount, payment_mode FROM payments WHERE payment_id = ? AND invoice_id = ? FOR UPDATE")) {
            ps.setInt(1, req.getPaymentId());
            ps.setInt(2, req.getInvoiceId());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new ValidationException("Original payment not found for this invoice.");
                paymentAmount = rs.getBigDecimal("amount");
                paymentModeStr = rs.getString("payment_mode");
            }
        }
        BigDecimal alreadyRefunded = BigDecimal.ZERO;
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COALESCE(SUM(refund_amount), 0.00) FROM refunds WHERE payment_id = ?")) {
            ps.setInt(1, req.getPaymentId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) alreadyRefunded = rs.getBigDecimal(1);
            }
        }
        BigDecimal eligible = paymentAmount.subtract(alreadyRefunded);
        if (req.getRequestedAmount().compareTo(eligible) > 0) {
            throw new ValidationException("Refund amount exceeds remaining refundable payment balance INR " + eligible);
        }

        Integer openShiftId = null;
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT shift_id FROM cashier_shifts WHERE branch_id = ? AND cashier_user_id = ? AND status = 'OPEN'")) {
            ps.setInt(1, branchId);
            ps.setInt(2, executor.getUserId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) openShiftId = rs.getInt(1);
            }
        }

        String refundNo = "RFND-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        try (PreparedStatement ps = conn.prepareStatement(
                """
                INSERT INTO refunds (
                    branch_id, invoice_id, payment_id, approval_request_id, refund_no,
                    refund_amount, refund_mode, reason, external_reference, verification_status,
                    requested_by, approved_by, executed_by, shift_id
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'MANUALLY_VERIFIED', ?, ?, ?, ?)
                """)) {
            ps.setInt(1, branchId);
            ps.setInt(2, req.getInvoiceId());
            ps.setInt(3, req.getPaymentId());
            ps.setInt(4, req.getRequestId());
            ps.setString(5, refundNo);
            ps.setBigDecimal(6, req.getRequestedAmount());
            ps.setString(7, paymentModeStr);
            ps.setString(8, req.getReason());
            if (externalRef == null || externalRef.isBlank()) ps.setNull(9, Types.VARCHAR);
            else ps.setString(9, externalRef.trim());
            ps.setInt(10, req.getRequestedBy());
            if (req.getDecidedBy() == null) ps.setNull(11, Types.INTEGER);
            else ps.setInt(11, req.getDecidedBy());
            ps.setInt(12, executor.getUserId());
            if (openShiftId == null) ps.setNull(13, Types.INTEGER);
            else ps.setInt(13, openShiftId);
            ps.executeUpdate();
        }

        if (openShiftId != null) {
            boolean isCash = "CASH".equals(paymentModeStr);
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE cashier_shifts SET total_refunds = total_refunds + ?, cash_refunds = cash_refunds + ? WHERE shift_id = ?")) {
                ps.setBigDecimal(1, req.getRequestedAmount());
                ps.setBigDecimal(2, isCash ? req.getRequestedAmount() : BigDecimal.ZERO);
                ps.setInt(3, openShiftId);
                ps.executeUpdate();
            }
        }

        if (auditRepo != null) {
            auditRepo.insert(conn, branchId, executor.getUserId(), executor.getUsername(),
                    AuditAction.REFUND_EXECUTED.name(), "REFUND", refundNo,
                    AuditOutcome.SUCCESS, "reqId=" + req.getRequestId() + ",amount=" + req.getRequestedAmount());
        }
    }

    public List<RefundRecord> findRefundHistory(int branchId, int limit) {
        String sql = "SELECT * FROM refunds WHERE branch_id = ? ORDER BY created_at DESC LIMIT ?";
        List<RefundRecord> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, Math.max(1, Math.min(limit, 100)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapRefund(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load refund history.", e);
        }
    }

    public Optional<RefundRecord> findRefundByNo(int branchId, String refundNo) {
        String sql = "SELECT * FROM refunds WHERE branch_id = ? AND UPPER(refund_no) = UPPER(?)";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setString(2, refundNo.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRefund(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load refund.", e);
        }
    }

    public List<CreditNote> findCreditNotes(int branchId, int limit) {
        String sql = "SELECT * FROM credit_notes WHERE branch_id = ? ORDER BY created_at DESC LIMIT ?";
        List<CreditNote> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, Math.max(1, Math.min(limit, 100)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapCreditNote(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load credit notes.", e);
        }
    }

    public String findInvoiceNoById(int invoiceId) {
        String sql = "SELECT invoice_no FROM invoices WHERE invoice_id = ?";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, invoiceId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getString("invoice_no");
                throw new ResourceNotFoundException("Invoice not found for ID " + invoiceId);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to look up invoice number.", e);
        }
    }

    private void markExpired(Connection conn, int branchId, int requestId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE financial_approval_requests SET status = 'EXPIRED', version = version + 1 WHERE branch_id = ? AND request_id = ?")) {
            ps.setInt(1, branchId);
            ps.setInt(2, requestId);
            ps.executeUpdate();
        }
    }

    private List<FinancialApprovalRequest> queryRequests(String sql, int branchId, Integer userId) {
        List<FinancialApprovalRequest> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            if (userId != null) ps.setInt(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapRequest(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to query financial approval requests.", e);
        }
    }

    private DiscountPolicy mapPolicy(ResultSet rs) throws SQLException {
        DiscountPolicy p = new DiscountPolicy();
        p.setPolicyId(rs.getInt("policy_id"));
        p.setBranchId(rs.getInt("branch_id"));
        p.setPolicyName(rs.getString("policy_name"));
        p.setMaxAutoPercent(rs.getBigDecimal("max_auto_percent"));
        p.setMaxApprovalPercent(rs.getBigDecimal("max_approval_percent"));
        p.setMaxFixedAmount(rs.getBigDecimal("max_fixed_amount"));
        p.setAllowWaiver(rs.getBoolean("allow_waiver"));
        p.setServiceCategory(rs.getString("service_category"));
        p.setDepartmentId(rs.getObject("department_id", Integer.class));
        p.setActive(rs.getBoolean("is_active"));
        p.setUpdatedBy(rs.getObject("updated_by", Integer.class));
        p.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        p.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return p;
    }

    private FinancialApprovalRequest mapRequest(ResultSet rs) throws SQLException {
        FinancialApprovalRequest r = new FinancialApprovalRequest();
        r.setRequestId(rs.getInt("request_id"));
        r.setBranchId(rs.getInt("branch_id"));
        r.setRequestType(ApprovalRequestType.valueOf(rs.getString("request_type")));
        r.setInvoiceId(rs.getInt("invoice_id"));
        r.setPaymentId(rs.getObject("payment_id", Integer.class));
        r.setRequestedAmount(rs.getBigDecimal("requested_amount"));
        r.setDiscountPercent(rs.getBigDecimal("discount_percent"));
        r.setTargetSnapshotAmount(rs.getBigDecimal("target_snapshot_amount"));
        r.setReason(rs.getString("reason"));
        r.setRequestedBy(rs.getInt("requested_by"));
        r.setRequestedAt(rs.getObject("requested_at", OffsetDateTime.class));
        r.setDecidedBy(rs.getObject("decided_by", Integer.class));
        r.setDecidedAt(rs.getObject("decided_at", OffsetDateTime.class));
        r.setDecisionNotes(rs.getString("decision_notes"));
        r.setExecutedBy(rs.getObject("executed_by", Integer.class));
        r.setExecutedAt(rs.getObject("executed_at", OffsetDateTime.class));
        r.setExpiresAt(rs.getObject("expires_at", OffsetDateTime.class));
        r.setStatus(ApprovalStatus.valueOf(rs.getString("status")));
        r.setVersion(rs.getInt("version"));
        return r;
    }

    private RefundRecord mapRefund(ResultSet rs) throws SQLException {
        RefundRecord r = new RefundRecord();
        r.setRefundId(rs.getInt("refund_id"));
        r.setBranchId(rs.getInt("branch_id"));
        r.setInvoiceId(rs.getInt("invoice_id"));
        r.setPaymentId(rs.getInt("payment_id"));
        r.setApprovalRequestId(rs.getObject("approval_request_id", Integer.class));
        r.setRefundNo(rs.getString("refund_no"));
        r.setRefundAmount(rs.getBigDecimal("refund_amount"));
        r.setRefundMode(PaymentMode.valueOf(rs.getString("refund_mode")));
        r.setReason(rs.getString("reason"));
        r.setExternalReference(rs.getString("external_reference"));
        r.setVerificationStatus(rs.getString("verification_status"));
        r.setRequestedBy(rs.getInt("requested_by"));
        r.setApprovedBy(rs.getObject("approved_by", Integer.class));
        r.setExecutedBy(rs.getInt("executed_by"));
        r.setShiftId(rs.getObject("shift_id", Integer.class));
        r.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        return r;
    }

    private CreditNote mapCreditNote(ResultSet rs) throws SQLException {
        CreditNote c = new CreditNote();
        c.setCreditNoteId(rs.getInt("credit_note_id"));
        c.setBranchId(rs.getInt("branch_id"));
        c.setCreditNoteNo(rs.getString("credit_note_no"));
        c.setInvoiceId(rs.getInt("invoice_id"));
        c.setApprovalRequestId(rs.getObject("approval_request_id", Integer.class));
        c.setAmount(rs.getBigDecimal("amount"));
        c.setReason(rs.getString("reason"));
        c.setCreatedBy(rs.getInt("created_by"));
        c.setStatus(rs.getString("status"));
        c.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        return c;
    }
}
