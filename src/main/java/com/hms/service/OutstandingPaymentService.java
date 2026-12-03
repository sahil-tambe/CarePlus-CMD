package com.hms.service;

import com.hms.config.DatabaseConfig;
import com.hms.exception.*;
import com.hms.model.PaymentMode;
import java.math.BigDecimal;
import java.sql.*;

/** Record a later payment against an existing invoice, without recreating the bill. */
public final class OutstandingPaymentService {
    public BigDecimal record(int branchId, String invoiceNo, BigDecimal amount, PaymentMode mode, String reference, int actor) {
        BillingRules.payment(amount, mode, reference);
        if (branchId != 1 || amount.signum() <= 0) throw new ValidationException("Positive payment and branch 1 required.");
        try (Connection c = DatabaseConfig.getConnection()) {
            c.setAutoCommit(false);
            try {
                int id; BigDecimal paid, due;
                try (PreparedStatement p = c.prepareStatement("SELECT invoice_id,total_amount,waived_amount,paid_amount FROM invoices WHERE invoice_no=? AND branch_id=? FOR UPDATE")) {
                    p.setString(1, invoiceNo); p.setInt(2, branchId);
                    try (ResultSet r = p.executeQuery()) {
                        if (!r.next()) throw new ValidationException("Invoice not found.");
                        id = r.getInt(1); paid = r.getBigDecimal(4); due = r.getBigDecimal(2).subtract(r.getBigDecimal(3)).subtract(paid);
                    }
                }
                if (amount.compareTo(due) > 0) throw new ValidationException("Payment exceeds outstanding INR " + due);
                BigDecimal remaining = due.subtract(amount);
                try (PreparedStatement p = c.prepareStatement("INSERT INTO payments(invoice_id,amount,payment_mode,reference_no) VALUES(?,?,?,?)")) {
                    p.setInt(1,id); p.setBigDecimal(2,amount); p.setString(3,mode.name()); p.setString(4,reference == null ? null : reference.trim()); p.executeUpdate();
                }
                try (PreparedStatement p = c.prepareStatement("UPDATE invoices SET paid_amount=?,status=? WHERE invoice_id=?")) {
                    p.setBigDecimal(1,paid.add(amount)); p.setString(2,remaining.signum()==0 ? "PAID" : "PARTIAL"); p.setInt(3,id); p.executeUpdate();
                }
                try (PreparedStatement p = c.prepareStatement("INSERT INTO audit_logs(user_id,action,entity_type,entity_id,details) VALUES(?,'RECORD_PAYMENT','INVOICE',?,?)")) {
                    p.setInt(1,actor); p.setString(2,invoiceNo); p.setString(3,"Payment="+amount+", remaining="+remaining); p.executeUpdate();
                }
                c.commit(); return remaining;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                if (e instanceof ValidationException v) throw v;
                if (e instanceof SQLException sql && "23505".equals(sql.getSQLState())) throw new ValidationException("Duplicate payment reference.");
                throw new DatabaseException("Payment failed; transaction rolled back.", e);
            }
        } catch (SQLException e) { throw new DatabaseException("Payment database error.", e); }
    }
}
