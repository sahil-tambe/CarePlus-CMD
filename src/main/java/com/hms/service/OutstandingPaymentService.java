package com.hms.service;

import com.hms.config.DatabaseConfig;
import com.hms.exception.*;
import com.hms.model.*;
import com.hms.repository.AuditRepository;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Record a later payment against an existing invoice, without recreating the bill. */
public final class OutstandingPaymentService {

    public BigDecimal record(int branchId, String invoiceNo, BigDecimal amount, PaymentMode mode, String reference, int actor) {
        return recordWithReceipt(branchId, invoiceNo, amount, mode, reference, actor).getAmount();
    }

    public PaymentRecord recordWithReceipt(
            int branchId, String invoiceNo, BigDecimal amount, PaymentMode mode, String reference, int actor) {
        List<PaymentRecord> results = recordSplitPayments(
                branchId, invoiceNo,
                List.of(new SplitPaymentRequest(amount, mode, reference)),
                actor);
        return results.get(0);
    }

    public record SplitPaymentRequest(BigDecimal amount, PaymentMode mode, String reference) {}

    public List<PaymentRecord> recordSplitPayments(
            int branchId, String invoiceNo, List<SplitPaymentRequest> parts, int actor) {
        if (branchId != 1 || parts == null || parts.isEmpty()) {
            throw new ValidationException("At least one valid payment and branch 1 required.");
        }
        BigDecimal totalBatch = BigDecimal.ZERO;
        for (SplitPaymentRequest part : parts) {
            if (part == null || part.amount() == null || part.amount().signum() <= 0) {
                throw new ValidationException("Each payment split must be positive.");
            }
            BillingRules.payment(part.amount(), part.mode(), part.reference());
            totalBatch = totalBatch.add(BillingRules.money(part.amount()));
        }

        try (Connection c = DatabaseConfig.getConnection()) {
            c.setAutoCommit(false);
            try {
                int id;
                BigDecimal paid, due;
                String status;
                try (PreparedStatement p = c.prepareStatement(
                        "SELECT invoice_id,total_amount,waived_amount,paid_amount,status FROM invoices WHERE invoice_no=? AND branch_id=? FOR UPDATE")) {
                    p.setString(1, invoiceNo);
                    p.setInt(2, branchId);
                    try (ResultSet r = p.executeQuery()) {
                        if (!r.next()) throw new ValidationException("Invoice not found.");
                        id = r.getInt(1);
                        paid = r.getBigDecimal(4);
                        due = r.getBigDecimal(2).subtract(r.getBigDecimal(3)).subtract(paid);
                        status = r.getString(5);
                    }
                }
                if ("WAIVED".equals(status) || "PAID".equals(status)) {
                    throw new ValidationException("Invoice is already " + status + ".");
                }
                if (totalBatch.compareTo(due) > 0) {
                    throw new ValidationException("Payment exceeds outstanding INR " + due);
                }

                Integer openShiftId = null;
                try (PreparedStatement sPs = c.prepareStatement(
                        "SELECT shift_id FROM cashier_shifts WHERE branch_id=? AND cashier_user_id=? AND status='OPEN'")) {
                    sPs.setInt(1, branchId);
                    sPs.setInt(2, actor);
                    try (ResultSet rs = sPs.executeQuery()) {
                        if (rs.next()) openShiftId = rs.getInt(1);
                    }
                }

                List<PaymentRecord> recorded = new ArrayList<>();
                for (SplitPaymentRequest part : parts) {
                    String receiptNo = "RCPT-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                            + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
                    String cleanRef = part.reference() == null ? null : part.reference().trim();
                    try (PreparedStatement p = c.prepareStatement(
                            "INSERT INTO payments(invoice_id,amount,payment_mode,reference_no,receipt_no,collected_by,shift_id,verification_status) VALUES(?,?,?,?,?,?,?,'MANUALLY_VERIFIED') RETURNING payment_id, created_at")) {
                        p.setInt(1, id);
                        p.setBigDecimal(2, BillingRules.money(part.amount()));
                        p.setString(3, part.mode().name());
                        p.setString(4, cleanRef);
                        p.setString(5, receiptNo);
                        p.setInt(6, actor);
                        if (openShiftId != null) p.setInt(7, openShiftId); else p.setNull(7, Types.INTEGER);
                        try (ResultSet rs = p.executeQuery()) {
                            rs.next();
                            PaymentRecord pr = new PaymentRecord();
                            pr.setPaymentId(rs.getInt("payment_id"));
                            pr.setInvoiceId(id);
                            pr.setInvoiceNo(invoiceNo);
                            pr.setReceiptNo(receiptNo);
                            pr.setAmount(BillingRules.money(part.amount()));
                            pr.setPaymentMode(part.mode());
                            pr.setReferenceNo(cleanRef);
                            pr.setCollectedBy(actor);
                            pr.setShiftId(openShiftId);
                            pr.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
                            recorded.add(pr);
                        }
                    }
                }

                BigDecimal remaining = due.subtract(totalBatch);
                try (PreparedStatement p = c.prepareStatement("UPDATE invoices SET paid_amount=?,status=? WHERE invoice_id=?")) {
                    p.setBigDecimal(1, paid.add(totalBatch));
                    p.setString(2, remaining.signum() == 0 ? "PAID" : "PARTIAL");
                    p.setInt(3, id);
                    p.executeUpdate();
                }
                try (PreparedStatement p = c.prepareStatement(
                        "INSERT INTO audit_logs(user_id,action,entity_type,entity_id,details) VALUES(?,'RECORD_PAYMENT','INVOICE',?,?)")) {
                    p.setInt(1, actor);
                    p.setString(2, invoiceNo);
                    p.setString(3, "Payment=" + totalBatch + ", remaining=" + remaining);
                    p.executeUpdate();
                }

                c.commit();
                return recorded;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                if (e instanceof ValidationException v) throw v;
                if (e instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                    throw new ValidationException("Duplicate payment reference.");
                }
                throw new DatabaseException("Payment failed; transaction rolled back.", e);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Payment database error.", e);
        }
    }
}
