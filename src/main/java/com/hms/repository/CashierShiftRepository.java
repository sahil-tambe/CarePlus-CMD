package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ValidationException;
import com.hms.model.AuditAction;
import com.hms.model.AuditOutcome;
import com.hms.model.CashierShift;
import com.hms.model.User;

import java.math.BigDecimal;
import java.sql.*;
import java.time.OffsetDateTime;
import java.util.*;

public class CashierShiftRepository {

    public Optional<CashierShift> findOpenShift(int branchId, int cashierUserId) {
        String sql = """
                SELECT * FROM cashier_shifts
                WHERE branch_id = ? AND cashier_user_id = ? AND status = 'OPEN'
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, cashierUserId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to check open cashier shift.", e);
        }
    }

    public Optional<CashierShift> findById(int branchId, int shiftId) {
        String sql = "SELECT * FROM cashier_shifts WHERE branch_id = ? AND shift_id = ?";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, shiftId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to fetch cashier shift.", e);
        }
    }

    public CashierShift openShift(int branchId, User cashier, BigDecimal openingCash, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO cashier_shifts (branch_id, cashier_user_id, opened_at, opening_cash, status)
                VALUES (?, ?, CURRENT_TIMESTAMP, ?, 'OPEN')
                RETURNING shift_id, opened_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                CashierShift shift = new CashierShift();
                shift.setBranchId(branchId);
                shift.setCashierUserId(cashier.getUserId());
                shift.setOpeningCash(openingCash);
                shift.setStatus("OPEN");
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, cashier.getUserId());
                    ps.setBigDecimal(3, openingCash);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            shift.setShiftId(rs.getInt("shift_id"));
                            shift.setOpenedAt(rs.getObject("opened_at", OffsetDateTime.class));
                        }
                    }
                }
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, cashier.getUserId(), cashier.getUsername(),
                            AuditAction.CASHIER_SHIFT_OPENED.name(), "SHIFT",
                            String.valueOf(shift.getShiftId()), AuditOutcome.SUCCESS,
                            "openingCash=" + openingCash);
                }
                conn.commit();
                return shift;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                if (e instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                    throw new ValidationException("You already have an open cashier shift.");
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to open cashier shift.", e);
        }
    }

    public Map<String, BigDecimal> summarizeShiftPayments(int shiftId) {
        String sql = """
                SELECT payment_mode, COALESCE(SUM(amount), 0.00) AS total
                FROM payments
                WHERE shift_id = ?
                GROUP BY payment_mode
                ORDER BY payment_mode
                """;
        Map<String, BigDecimal> totals = new LinkedHashMap<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, shiftId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    totals.put(rs.getString("payment_mode"), rs.getBigDecimal("total"));
                }
            }
            return totals;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to summarize shift payments.", e);
        }
    }

    public Map<String, BigDecimal> summarizeShiftRefunds(int shiftId) {
        String sql = """
                SELECT refund_mode, COALESCE(SUM(refund_amount), 0.00) AS total
                FROM refunds
                WHERE shift_id = ? AND refund_status = 'COMPLETED'
                GROUP BY refund_mode
                ORDER BY refund_mode
                """;
        Map<String, BigDecimal> totals = new LinkedHashMap<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, shiftId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    totals.put(rs.getString("refund_mode"), rs.getBigDecimal("total"));
                }
            }
            return totals;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to summarize shift refunds.", e);
        }
    }

    public CashierShift closeShift(
            int branchId,
            int shiftId,
            User actor,
            BigDecimal actualCash,
            String notes,
            AuditRepository auditRepo) {
        String lockSql = "SELECT * FROM cashier_shifts WHERE branch_id = ? AND shift_id = ? FOR UPDATE";
        String cashSql = """
                SELECT COALESCE(SUM(amount), 0.00)
                FROM payments
                WHERE shift_id = ? AND payment_mode = 'CASH'
                """;
        String closeSql = """
                UPDATE cashier_shifts
                SET closed_at = CURRENT_TIMESTAMP,
                    expected_cash = ?,
                    actual_cash = ?,
                    cash_difference = ?,
                    status = 'CLOSED',
                    notes = ?
                WHERE shift_id = ? AND branch_id = ? AND status = 'OPEN'
                RETURNING closed_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                CashierShift shift;
                try (PreparedStatement ps = conn.prepareStatement(lockSql)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, shiftId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new ValidationException("Cashier shift not found.");
                        }
                        shift = mapRow(rs);
                    }
                }
                if (!"OPEN".equals(shift.getStatus())) {
                    throw new ValidationException("Cashier shift is already closed.");
                }

                BigDecimal cashCollected = BigDecimal.ZERO;
                try (PreparedStatement ps = conn.prepareStatement(cashSql)) {
                    ps.setInt(1, shiftId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            cashCollected = rs.getBigDecimal(1);
                        }
                    }
                }

                BigDecimal cashRefunds = BigDecimal.ZERO;
                String cashRefundSql = """
                        SELECT COALESCE(SUM(refund_amount), 0.00)
                        FROM refunds
                        WHERE shift_id = ? AND refund_mode = 'CASH' AND refund_status = 'COMPLETED'
                        """;
                try (PreparedStatement ps = conn.prepareStatement(cashRefundSql)) {
                    ps.setInt(1, shiftId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            cashRefunds = rs.getBigDecimal(1);
                        }
                    }
                }

                BigDecimal expectedCash = shift.getOpeningCash().add(cashCollected).subtract(cashRefunds);
                BigDecimal cashDifference = actualCash.subtract(expectedCash);

                try (PreparedStatement ps = conn.prepareStatement(closeSql)) {
                    ps.setBigDecimal(1, expectedCash);
                    ps.setBigDecimal(2, actualCash);
                    ps.setBigDecimal(3, cashDifference);
                    ps.setString(4, notes == null || notes.isBlank() ? null : notes.trim());
                    ps.setInt(5, shiftId);
                    ps.setInt(6, branchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            shift.setClosedAt(rs.getObject("closed_at", OffsetDateTime.class));
                        }
                    }
                }

                shift.setExpectedCash(expectedCash);
                shift.setActualCash(actualCash);
                shift.setCashDifference(cashDifference);
                shift.setStatus("CLOSED");
                shift.setNotes(notes);

                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.CASHIER_SHIFT_CLOSED.name(), "SHIFT",
                            String.valueOf(shiftId), AuditOutcome.SUCCESS,
                            "expected=" + expectedCash + ",actual=" + actualCash + ",diff=" + cashDifference);
                    if (cashDifference.signum() != 0) {
                        auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                                AuditAction.CASH_DISCREPANCY_RECORDED.name(), "SHIFT",
                                String.valueOf(shiftId), AuditOutcome.SUCCESS,
                                "diff=" + cashDifference);
                    }
                }

                conn.commit();
                return shift;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to close cashier shift.", e);
        }
    }

    private CashierShift mapRow(ResultSet rs) throws SQLException {
        CashierShift s = new CashierShift();
        s.setShiftId(rs.getInt("shift_id"));
        s.setBranchId(rs.getInt("branch_id"));
        s.setCashierUserId(rs.getInt("cashier_user_id"));
        s.setOpenedAt(rs.getObject("opened_at", OffsetDateTime.class));
        s.setOpeningCash(rs.getBigDecimal("opening_cash"));
        s.setClosedAt(rs.getObject("closed_at", OffsetDateTime.class));
        s.setExpectedCash(rs.getBigDecimal("expected_cash"));
        s.setActualCash(rs.getBigDecimal("actual_cash"));
        s.setCashDifference(rs.getBigDecimal("cash_difference"));
        s.setStatus(rs.getString("status"));
        s.setReviewedBy(rs.getObject("reviewed_by", Integer.class));
        s.setNotes(rs.getString("notes"));
        BigDecimal cashRef = rs.getBigDecimal("cash_refunds");
        s.setCashRefunds(cashRef != null ? cashRef : BigDecimal.ZERO);
        BigDecimal totRef = rs.getBigDecimal("total_refunds");
        s.setTotalRefunds(totRef != null ? totRef : BigDecimal.ZERO);
        return s;
    }
}
