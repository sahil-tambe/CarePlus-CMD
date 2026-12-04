package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.*;
import com.hms.model.*;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;

public class InvoiceRepository {

    public Invoice findByNumber(String number) {
        try (Connection c = DatabaseConfig.getConnection()) {
            Invoice i;
            try (PreparedStatement p = c.prepareStatement("SELECT * FROM invoices WHERE invoice_no=? AND branch_id=1")) {
                p.setString(1, number);
                try (ResultSet r = p.executeQuery()) {
                    if (!r.next()) throw new ResourceNotFoundException("Invoice not found.");
                    i = map(r);
                }
            }
            List<InvoiceItem> items = new ArrayList<>();
            try (PreparedStatement p = c.prepareStatement("SELECT * FROM invoice_items WHERE invoice_id=? ORDER BY item_id")) {
                p.setInt(1, i.getInvoiceId());
                try (ResultSet r = p.executeQuery()) {
                    while (r.next()) {
                        InvoiceItem item = new InvoiceItem();
                        item.setItemId(r.getInt("item_id"));
                        item.setInvoiceId(r.getInt("invoice_id"));
                        item.setItemType(r.getString("item_type"));
                        item.setMedicineId(r.getObject("medicine_id", Integer.class));
                        item.setDescription(r.getString("description"));
                        item.setQuantity(r.getInt("quantity"));
                        item.setUnitPrice(r.getBigDecimal("unit_price"));
                        item.setLineTotal(r.getBigDecimal("line_total"));
                        items.add(item);
                    }
                }
            }
            i.setItems(items);
            return i;
        } catch (SQLException e) {
            throw new DatabaseException("Unable to load invoice.", e);
        }
    }

    public List<Invoice> outstanding(int patientId) {
        List<Invoice> list = new ArrayList<>();
        try (Connection c = DatabaseConfig.getConnection();
                PreparedStatement p = c.prepareStatement(
                        "SELECT * FROM invoices WHERE branch_id=1 AND patient_id=? AND status NOT IN ('CANCELLED', 'DRAFT') AND total_amount-waived_amount-COALESCE(credit_note_amount,0)-paid_amount>0 ORDER BY created_at DESC")) {
            p.setInt(1, patientId);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) list.add(map(r));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Unable to load outstanding invoices.", e);
        }
    }

    public List<Invoice> findOutstandingAll(LocalDate from, LocalDate to, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        String sql = """
                SELECT * FROM invoices
                WHERE branch_id = 1
                  AND status NOT IN ('CANCELLED', 'DRAFT')
                  AND total_amount - waived_amount - COALESCE(credit_note_amount, 0) - paid_amount > 0
                  AND (?::date IS NULL OR created_at::date >= ?)
                  AND (?::date IS NULL OR created_at::date <= ?)
                ORDER BY created_at ASC
                LIMIT ?
                """;
        List<Invoice> list = new ArrayList<>();
        try (Connection c = DatabaseConfig.getConnection();
                PreparedStatement p = c.prepareStatement(sql)) {
            setNullableDate(p, 1, from);
            setNullableDate(p, 2, from);
            setNullableDate(p, 3, to);
            setNullableDate(p, 4, to);
            p.setInt(5, safeLimit);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) list.add(map(r));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Unable to load outstanding invoices.", e);
        }
    }

    public List<Invoice> searchInvoices(String keyword, LocalDate from, LocalDate to, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        String pattern = keyword == null || keyword.isBlank() ? "%" : "%" + keyword.trim() + "%";
        String sql = """
                SELECT i.* FROM invoices i
                JOIN patients pt ON i.patient_id = pt.patient_id
                WHERE i.branch_id = 1
                  AND (UPPER(i.invoice_no) LIKE UPPER(?) OR LOWER(pt.full_name) LIKE LOWER(?) OR UPPER(pt.uhid) LIKE UPPER(?))
                  AND (?::date IS NULL OR i.created_at::date >= ?)
                  AND (?::date IS NULL OR i.created_at::date <= ?)
                ORDER BY i.created_at DESC, i.invoice_id DESC
                LIMIT ?
                """;
        List<Invoice> list = new ArrayList<>();
        try (Connection c = DatabaseConfig.getConnection();
                PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, pattern);
            p.setString(2, pattern);
            p.setString(3, pattern);
            setNullableDate(p, 4, from);
            setNullableDate(p, 5, from);
            setNullableDate(p, 6, to);
            setNullableDate(p, 7, to);
            p.setInt(8, safeLimit);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) list.add(map(r));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Unable to search invoices.", e);
        }
    }

    public List<PaymentRecord> findPaymentsByInvoice(int invoiceId) {
        String sql = """
                SELECT p.*, i.invoice_no
                FROM payments p
                JOIN invoices i ON p.invoice_id = i.invoice_id
                WHERE p.invoice_id = ?
                ORDER BY p.created_at ASC, p.payment_id ASC
                """;
        List<PaymentRecord> list = new ArrayList<>();
        try (Connection c = DatabaseConfig.getConnection();
                PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, invoiceId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapPayment(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Unable to load payment history.", e);
        }
    }

    public Optional<PaymentRecord> findPaymentByReceiptNo(String receiptNo) {
        String sql = """
                SELECT p.*, i.invoice_no
                FROM payments p
                JOIN invoices i ON p.invoice_id = i.invoice_id
                WHERE UPPER(p.receipt_no) = UPPER(?)
                """;
        try (Connection c = DatabaseConfig.getConnection();
                PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, receiptNo.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapPayment(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Unable to find payment receipt.", e);
        }
    }

    public FinancialReportSummary generateFinancialReport(int branchId, LocalDate from, LocalDate to) {
        String invSummarySql = """
                SELECT COALESCE(SUM(CASE WHEN status NOT IN ('CANCELLED', 'DRAFT') THEN subtotal ELSE 0 END), 0.00) AS gross_billed,
                       COALESCE(SUM(CASE WHEN status NOT IN ('CANCELLED', 'DRAFT') THEN discount ELSE 0 END), 0.00) AS total_discounts,
                       COALESCE(SUM(CASE WHEN status NOT IN ('CANCELLED', 'DRAFT') THEN waived_amount ELSE 0 END), 0.00) AS total_waived,
                       COALESCE(SUM(CASE WHEN status NOT IN ('CANCELLED', 'DRAFT') THEN COALESCE(credit_note_amount, 0) ELSE 0 END), 0.00) AS total_credit_notes,
                       COALESCE(SUM(CASE WHEN status = 'CANCELLED' THEN total_amount ELSE 0 END), 0.00) AS cancelled_amount,
                       COALESCE(SUM(CASE WHEN status NOT IN ('CANCELLED', 'DRAFT') THEN GREATEST(total_amount - waived_amount - COALESCE(credit_note_amount, 0), 0) ELSE 0 END), 0.00) AS net_billed,
                       COALESCE(SUM(CASE WHEN status NOT IN ('CANCELLED', 'DRAFT') THEN GREATEST(total_amount - waived_amount - COALESCE(credit_note_amount, 0) - paid_amount, 0) ELSE 0 END), 0.00) AS total_outstanding
                FROM invoices
                WHERE branch_id = ?
                  AND (?::date IS NULL OR created_at::date >= ?)
                  AND (?::date IS NULL OR created_at::date <= ?)
                """;
        String collectedSql = """
                SELECT COALESCE(SUM(p.amount), 0.00)
                FROM payments p
                JOIN invoices i ON p.invoice_id = i.invoice_id
                WHERE i.branch_id = ?
                  AND (?::date IS NULL OR p.created_at::date >= ?)
                  AND (?::date IS NULL OR p.created_at::date <= ?)
                """;
        String refundsSql = """
                SELECT COALESCE(SUM(r.refund_amount), 0.00)
                FROM refunds r
                JOIN invoices i ON r.invoice_id = i.invoice_id
                WHERE i.branch_id = ?
                  AND r.refund_status = 'COMPLETED'
                  AND (?::date IS NULL OR r.created_at::date >= ?)
                  AND (?::date IS NULL OR r.created_at::date <= ?)
                """;
        String byMethodSql = """
                SELECT p.payment_mode, COALESCE(SUM(p.amount), 0.00)
                FROM payments p
                JOIN invoices i ON p.invoice_id = i.invoice_id
                WHERE i.branch_id = ?
                  AND (?::date IS NULL OR p.created_at::date >= ?)
                  AND (?::date IS NULL OR p.created_at::date <= ?)
                GROUP BY p.payment_mode
                ORDER BY p.payment_mode
                """;
        String refundsByMethodSql = """
                SELECT r.refund_mode, COALESCE(SUM(r.refund_amount), 0.00)
                FROM refunds r
                JOIN invoices i ON r.invoice_id = i.invoice_id
                WHERE i.branch_id = ?
                  AND r.refund_status = 'COMPLETED'
                  AND (?::date IS NULL OR r.created_at::date >= ?)
                  AND (?::date IS NULL OR r.created_at::date <= ?)
                GROUP BY r.refund_mode
                ORDER BY r.refund_mode
                """;
        String byCategorySql = """
                SELECT ii.item_type, COALESCE(SUM(ii.line_total), 0.00)
                FROM invoice_items ii
                JOIN invoices i ON ii.invoice_id = i.invoice_id
                WHERE i.branch_id = ?
                  AND i.status NOT IN ('CANCELLED', 'DRAFT')
                  AND (?::date IS NULL OR i.created_at::date >= ?)
                  AND (?::date IS NULL OR i.created_at::date <= ?)
                GROUP BY ii.item_type
                ORDER BY ii.item_type
                """;
        String byDeptSql = """
                SELECT COALESCE(d.name, 'Unassigned / General') AS dept_name, COALESCE(SUM(i.paid_amount), 0.00)
                FROM invoices i
                LEFT JOIN departments d ON i.department_id = d.department_id
                WHERE i.branch_id = ?
                  AND i.status NOT IN ('CANCELLED', 'DRAFT')
                  AND (?::date IS NULL OR i.created_at::date >= ?)
                  AND (?::date IS NULL OR i.created_at::date <= ?)
                GROUP BY dept_name
                ORDER BY dept_name
                """;

        try (Connection c = DatabaseConfig.getConnection()) {
            BigDecimal gross = BigDecimal.ZERO, disc = BigDecimal.ZERO, waived = BigDecimal.ZERO;
            BigDecimal creditNotes = BigDecimal.ZERO, cancelled = BigDecimal.ZERO;
            BigDecimal net = BigDecimal.ZERO, out = BigDecimal.ZERO;
            try (PreparedStatement ps = c.prepareStatement(invSummarySql)) {
                ps.setInt(1, branchId);
                setNullableDate(ps, 2, from); setNullableDate(ps, 3, from);
                setNullableDate(ps, 4, to); setNullableDate(ps, 5, to);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        gross = rs.getBigDecimal("gross_billed");
                        disc = rs.getBigDecimal("total_discounts");
                        waived = rs.getBigDecimal("total_waived");
                        creditNotes = rs.getBigDecimal("total_credit_notes");
                        cancelled = rs.getBigDecimal("cancelled_amount");
                        net = rs.getBigDecimal("net_billed");
                        out = rs.getBigDecimal("total_outstanding");
                    }
                }
            }
            BigDecimal collected = BigDecimal.ZERO;
            try (PreparedStatement ps = c.prepareStatement(collectedSql)) {
                ps.setInt(1, branchId);
                setNullableDate(ps, 2, from); setNullableDate(ps, 3, from);
                setNullableDate(ps, 4, to); setNullableDate(ps, 5, to);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) collected = rs.getBigDecimal(1);
                }
            }
            BigDecimal totalRefunds = BigDecimal.ZERO;
            try (PreparedStatement ps = c.prepareStatement(refundsSql)) {
                ps.setInt(1, branchId);
                setNullableDate(ps, 2, from); setNullableDate(ps, 3, from);
                setNullableDate(ps, 4, to); setNullableDate(ps, 5, to);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) totalRefunds = rs.getBigDecimal(1);
                }
            }
            BigDecimal netCollections = collected.subtract(totalRefunds);
            Map<String, BigDecimal> byMethod = queryBreakdown(c, byMethodSql, branchId, from, to);
            Map<String, BigDecimal> byCategory = queryBreakdown(c, byCategorySql, branchId, from, to);
            Map<String, BigDecimal> byDept = queryBreakdown(c, byDeptSql, branchId, from, to);
            Map<String, BigDecimal> refundsByMethod = queryBreakdown(c, refundsByMethodSql, branchId, from, to);
            return new FinancialReportSummary(
                    gross, disc, waived, creditNotes, cancelled, net,
                    collected, totalRefunds, netCollections, out,
                    byMethod, byCategory, byDept, refundsByMethod);
        } catch (SQLException e) {
            throw new DatabaseException("Failed to generate financial summary.", e);
        }
    }

    private Map<String, BigDecimal> queryBreakdown(Connection c, String sql, int branchId, LocalDate from, LocalDate to)
            throws SQLException {
        Map<String, BigDecimal> map = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            setNullableDate(ps, 2, from); setNullableDate(ps, 3, from);
            setNullableDate(ps, 4, to); setNullableDate(ps, 5, to);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) map.put(rs.getString(1), rs.getBigDecimal(2));
            }
        }
        return map;
    }

    private void setNullableDate(PreparedStatement ps, int idx, LocalDate d) throws SQLException {
        if (d == null) ps.setNull(idx, Types.DATE);
        else ps.setDate(idx, java.sql.Date.valueOf(d));
    }

    private PaymentRecord mapPayment(ResultSet rs) throws SQLException {
        PaymentRecord pr = new PaymentRecord();
        pr.setPaymentId(rs.getInt("payment_id"));
        pr.setInvoiceId(rs.getInt("invoice_id"));
        pr.setInvoiceNo(rs.getString("invoice_no"));
        pr.setReceiptNo(rs.getString("receipt_no"));
        pr.setAmount(rs.getBigDecimal("amount"));
        pr.setPaymentMode(PaymentMode.valueOf(rs.getString("payment_mode")));
        pr.setReferenceNo(rs.getString("reference_no"));
        pr.setCollectedBy(rs.getObject("collected_by", Integer.class));
        pr.setShiftId(rs.getObject("shift_id", Integer.class));
        pr.setVerificationStatus(rs.getString("verification_status"));
        Timestamp ts = rs.getTimestamp("created_at");
        if (ts != null) pr.setCreatedAt(ts.toLocalDateTime());
        return pr;
    }

    private Invoice map(ResultSet r) throws SQLException {
        Invoice i = new Invoice();
        i.setInvoiceId(r.getInt("invoice_id"));
        i.setInvoiceNo(r.getString("invoice_no"));
        i.setBranchId(r.getInt("branch_id"));
        i.setPatientId(r.getInt("patient_id"));
        i.setAppointmentId(r.getObject("appointment_id", Integer.class));
        i.setAdmissionId(r.getObject("admission_id", Integer.class));
        i.setSubtotal(r.getBigDecimal("subtotal"));
        i.setDiscount(r.getBigDecimal("discount"));
        i.setWaivedAmount(r.getBigDecimal("waived_amount"));
        BigDecimal cn = r.getBigDecimal("credit_note_amount");
        i.setCreditNoteAmount(cn != null ? cn : BigDecimal.ZERO);
        i.setTaxAmount(r.getBigDecimal("tax_amount"));
        i.setTotalAmount(r.getBigDecimal("total_amount"));
        i.setPaidAmount(r.getBigDecimal("paid_amount"));
        i.setStatus(InvoiceStatus.valueOf(r.getString("status")));
        i.setCreatedBy(r.getObject("created_by", Integer.class));
        i.setConsultationInvoice(r.getBoolean("is_consultation_invoice"));
        i.setDepartmentId(r.getObject("department_id", Integer.class));
        Timestamp cancelledTs = r.getTimestamp("cancelled_at");
        if (cancelledTs != null) i.setCancelledAt(cancelledTs.toLocalDateTime());
        i.setCancelledBy(r.getObject("cancelled_by", Integer.class));
        i.setCancellationReason(r.getString("cancellation_reason"));
        Timestamp ts = r.getTimestamp("created_at");
        if (ts != null) i.setCreatedAt(ts.toLocalDateTime());
        return i;
    }
}
