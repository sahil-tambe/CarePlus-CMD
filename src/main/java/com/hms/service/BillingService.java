package com.hms.service;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public class BillingService {
    private static final Logger logger = LoggerFactory.getLogger(BillingService.class);

    private static BigDecimal zero(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }
    private static void validateEncounter(Connection conn, String table, String key, int id, int patientId, int branchId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM " + table + " WHERE " + key + " = ? AND patient_id = ? AND branch_id = ?")) {
            ps.setInt(1, id); ps.setInt(2, patientId); ps.setInt(3, branchId);
            try (ResultSet rs = ps.executeQuery()) { if (!rs.next()) throw new ValidationException("Encounter does not match patient and branch."); }
        }
    }

    public Invoice createInvoiceAndRecordPayment(int branchId,
            int patientId,
            Integer appointmentId,
            Integer admissionId,
            List<InvoiceItem> items,
            BigDecimal discount,
            BigDecimal waivedAmount,
            BigDecimal initialPayment,
            PaymentMode paymentMode,
            String referenceNo,
            Integer actorUserId) {

        BillingRules.validate(items, zero(discount), zero(waivedAmount), zero(initialPayment), paymentMode, referenceNo);
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Invoice invoice = createInvoiceAndRecordPayment(conn,
                        branchId, patientId, appointmentId, admissionId,
                        items, discount, waivedAmount, initialPayment,
                        paymentMode, referenceNo, actorUserId);
                conn.commit();
                return invoice;
            } catch (Exception ex) {
                try {
                    conn.rollback();
                    logger.warn("Rolled back billing transaction for patientId={} due to: {}", patientId,
                            ex.getMessage());
                } catch (SQLException rollbackEx) {
                    logger.error("Failed to rollback transaction: {}", rollbackEx.getMessage());
                }
                if (ex instanceof ValidationException ve) {
                    throw ve;
                }
                throw new DatabaseException("Billing transaction failed and was rolled back.", ex);
            } finally {
                try {
                    conn.setAutoCommit(true);
                } catch (SQLException e) {
                    logger.warn("Could not restore autoCommit=true: {}", e.getMessage());
                }
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to open database connection for billing.", e);
        }
    }

    public Invoice createInvoiceAndRecordPayment(Connection conn,
            int branchId,
            int patientId,
            Integer appointmentId,
            Integer admissionId,
            List<InvoiceItem> items,
            BigDecimal discount,
            BigDecimal waivedAmount,
            BigDecimal initialPayment,
            PaymentMode paymentMode,
            String referenceNo,
            Integer actorUserId) throws SQLException {

        if (branchId != 1) throw new ValidationException("Only branch 1 is supported.");
        BigDecimal safeDiscount = zero(discount);
        BigDecimal safeWaived = zero(waivedAmount);
        BigDecimal safePayment = zero(initialPayment);
        BigDecimal subtotal = BillingRules.validate(items, safeDiscount, safeWaived, safePayment, paymentMode, referenceNo);
        // The catalog price is authoritative. Reject a stale or manually altered pharmacy price.
        for (InvoiceItem item : items) {
            if (item.getMedicineId() == null) continue;
            try (PreparedStatement ps = conn.prepareStatement("SELECT name, unit_price FROM medicines WHERE medicine_id = ? AND branch_id = ? AND expiry_date > CURRENT_DATE FOR UPDATE")) {
                ps.setInt(1, item.getMedicineId()); ps.setInt(2, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next() || rs.getBigDecimal("unit_price").compareTo(item.getUnitPrice()) != 0)
                        throw new ValidationException("Medicine unavailable, expired, or catalog price changed.");
                    item.setDescription(rs.getString("name"));
                }
            }
        }
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM patients WHERE patient_id = ? AND branch_id = ?")) {
            ps.setInt(1, patientId); ps.setInt(2, branchId);
            try (ResultSet rs = ps.executeQuery()) { if (!rs.next()) throw new ValidationException("Patient not found in this branch."); }
        }
        if (appointmentId != null && admissionId != null) throw new ValidationException("Select either an OPD or IPD encounter.");
        if (appointmentId != null) validateEncounter(conn, "appointments", "appointment_id", appointmentId, patientId, branchId);
        if (admissionId != null) validateEncounter(conn, "ipd_admissions", "admission_id", admissionId, patientId, branchId);
        BigDecimal netTotal = subtotal.subtract(safeDiscount);
        BigDecimal payableAfterWaiver = netTotal.subtract(safeWaived);

        InvoiceStatus status;
        if (payableAfterWaiver.compareTo(BigDecimal.ZERO) == 0) {
            status = InvoiceStatus.WAIVED;
        } else if (safePayment.compareTo(payableAfterWaiver) == 0) {
            status = InvoiceStatus.PAID;
        } else if (safePayment.compareTo(BigDecimal.ZERO) > 0) {
            status = InvoiceStatus.PARTIAL;
        } else {
            status = InvoiceStatus.UNPAID;
        }

        String invoiceNo = "INV-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + java.util.UUID.randomUUID().toString().replace("-", "");

        String insertInvoiceSql = """
                INSERT INTO invoices
                    (invoice_no, branch_id, patient_id, appointment_id, admission_id,
                     subtotal, discount, waived_amount, total_amount, paid_amount, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING invoice_id, created_at
                """;

        String insertItemSql = """
                INSERT INTO invoice_items
                    (invoice_id, item_type, medicine_id, description, quantity, unit_price, line_total)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;

        String deductStockSql = """
                UPDATE medicines
                SET stock_qty = stock_qty - ?, updated_at = CURRENT_TIMESTAMP
                WHERE medicine_id = ? AND stock_qty >= ? AND branch_id = 1 AND expiry_date > CURRENT_DATE
                """;

        String insertPaymentSql = """
                INSERT INTO payments (invoice_id, amount, payment_mode, reference_no)
                VALUES (?, ?, ?, ?)
                """;

        String auditSql = """
                INSERT INTO audit_logs (user_id, action, entity_type, entity_id, details)
                VALUES (?, 'CREATE_INVOICE', 'INVOICE', ?, ?)
                """;

        int invoiceId;
        Timestamp createdTs;

        try (PreparedStatement ps = conn.prepareStatement(insertInvoiceSql)) {
            ps.setString(1, invoiceNo);
            ps.setInt(2, branchId);
            ps.setInt(3, patientId);
            if (appointmentId != null)
                ps.setInt(4, appointmentId);
            else
                ps.setNull(4, Types.INTEGER);
            if (admissionId != null)
                ps.setInt(5, admissionId);
            else
                ps.setNull(5, Types.INTEGER);
            ps.setBigDecimal(6, subtotal);
            ps.setBigDecimal(7, safeDiscount);
            ps.setBigDecimal(8, safeWaived);
            ps.setBigDecimal(9, netTotal);
            ps.setBigDecimal(10, safePayment);
            ps.setString(11, status.name());

            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                invoiceId = rs.getInt("invoice_id");
                createdTs = rs.getTimestamp("created_at");
            }
        }

        try (PreparedStatement itemPs = conn.prepareStatement(insertItemSql);
                PreparedStatement stockPs = conn.prepareStatement(deductStockSql)) {

            for (InvoiceItem item : items) {
                itemPs.setInt(1, invoiceId);
                itemPs.setString(2, item.getItemType());
                if (item.getMedicineId() != null) {
                    itemPs.setInt(3, item.getMedicineId());
                } else {
                    itemPs.setNull(3, Types.INTEGER);
                }
                itemPs.setString(4, item.getDescription());
                itemPs.setInt(5, item.getQuantity());
                itemPs.setBigDecimal(6, item.getUnitPrice());
                itemPs.setBigDecimal(7, item.getLineTotal());
                itemPs.addBatch();

                if ("PHARMACY".equalsIgnoreCase(item.getItemType()) && item.getMedicineId() != null) {
                    stockPs.setInt(1, item.getQuantity());
                    stockPs.setInt(2, item.getMedicineId());
                    stockPs.setInt(3, item.getQuantity());
                    int updated = stockPs.executeUpdate();
                    if (updated == 0) {
                        throw new ValidationException("Insufficient pharmacy stock for medicine ID "
                                + item.getMedicineId() + " (requested " + item.getQuantity() + ").");
                    }
                }
            }
            itemPs.executeBatch();
        }

        if (safePayment.compareTo(BigDecimal.ZERO) > 0) {
            if (paymentMode == null) {
                throw new ValidationException(
                        "Payment mode (CASH, UPI, CARD) is required when recording a payment.");
            }
            if (paymentMode == PaymentMode.UPI) {
                if (referenceNo == null || referenceNo.trim().isEmpty()
                        || "PENDING".equalsIgnoreCase(referenceNo.trim())
                        || "UNVERIFIED".equalsIgnoreCase(referenceNo.trim())) {
                    throw new ValidationException(
                            "UPI payment requires a valid transaction reference / UTR number. "
                                    + "Displaying or generating a UPI QR code does not constitute a verified payment until confirmed by reference number.");
                }
            }
            try (PreparedStatement payPs = conn.prepareStatement(insertPaymentSql)) {
                payPs.setInt(1, invoiceId);
                payPs.setBigDecimal(2, safePayment);
                payPs.setString(3, paymentMode.name());
                payPs.setString(4, referenceNo == null ? null : referenceNo.trim());
                payPs.executeUpdate();
            }
        }

        try (PreparedStatement auditPs = conn.prepareStatement(auditSql)) {
            if (actorUserId != null)
                auditPs.setInt(1, actorUserId);
            else
                auditPs.setNull(1, Types.INTEGER);
            auditPs.setString(2, invoiceNo);
            auditPs.setString(3, "Total=" + netTotal + ", Paid=" + safePayment + ", Status=" + status);
            auditPs.executeUpdate();
        }

        logger.info("Saved invoice {} (status={})", invoiceNo, status);

        Invoice invoice = new Invoice();
        invoice.setInvoiceId(invoiceId);
        invoice.setInvoiceNo(invoiceNo);
        invoice.setBranchId(branchId);
        invoice.setPatientId(patientId);
        invoice.setAppointmentId(appointmentId);
        invoice.setAdmissionId(admissionId);
        invoice.setSubtotal(subtotal);
        invoice.setDiscount(safeDiscount);
        invoice.setWaivedAmount(safeWaived);
        invoice.setTotalAmount(netTotal);
        invoice.setPaidAmount(safePayment);
        invoice.setStatus(status);
        invoice.setItems(items);
        if (createdTs != null) {
            invoice.setCreatedAt(createdTs.toLocalDateTime());
        }
        return invoice;
    }
}
