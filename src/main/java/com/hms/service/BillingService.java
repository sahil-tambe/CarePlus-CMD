package com.hms.service;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.PharmacyCatalogRepository;
import com.hms.repository.ProcurementRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class BillingService {
    private static final Logger logger = LoggerFactory.getLogger(BillingService.class);

    private static BigDecimal zero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static void validateEncounter(Connection conn, String table, String key, int id, int patientId, int branchId)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT 1 FROM " + table + " WHERE " + key + " = ? AND patient_id = ? AND branch_id = ?")) {
            ps.setInt(1, id);
            ps.setInt(2, patientId);
            ps.setInt(3, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new ValidationException("Encounter does not match patient and branch.");
                }
            }
        }
    }

    public Invoice createAppointmentConsultationInvoice(
            int branchId,
            int appointmentId,
            BigDecimal initialPayment,
            PaymentMode paymentMode,
            String referenceNo,
            Integer actorUserId) {
        if (branchId != 1) {
            throw new ValidationException("Only branch 1 is supported.");
        }
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                String apptSql = """
                        SELECT a.patient_id, a.doctor_id, a.visit_type, a.status, a.consultation_fee,
                               d.full_name AS doctor_name, d.new_visit_fee, d.followup_fee, d.department_id
                        FROM appointments a
                        JOIN doctors d ON a.doctor_id = d.doctor_id
                        WHERE a.appointment_id = ? AND a.branch_id = ?
                        FOR UPDATE
                        """;
                int patientId;
                String visitType;
                String apptStatus;
                BigDecimal fee;
                String doctorName;
                Integer deptId;
                try (PreparedStatement ps = conn.prepareStatement(apptSql)) {
                    ps.setInt(1, appointmentId);
                    ps.setInt(2, branchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new ValidationException("Appointment not found.");
                        }
                        patientId = rs.getInt("patient_id");
                        visitType = rs.getString("visit_type");
                        apptStatus = rs.getString("status");
                        BigDecimal snap = rs.getBigDecimal("consultation_fee");
                        BigDecimal fallback = "FOLLOW_UP".equals(visitType)
                                ? rs.getBigDecimal("followup_fee")
                                : rs.getBigDecimal("new_visit_fee");
                        fee = snap != null ? snap : fallback;
                        doctorName = rs.getString("doctor_name");
                        deptId = rs.getObject("department_id", Integer.class);
                    }
                }
                if ("CANCELLED".equals(apptStatus)) {
                    throw new ValidationException("Cannot bill a cancelled appointment.");
                }

                InvoiceItem item = new InvoiceItem();
                item.setItemType("CONSULTATION");
                item.setDescription("OPD Consultation - " + doctorName + " (" + visitType + ")");
                item.setQuantity(1);
                item.setUnitPrice(fee);

                Invoice inv = createInvoiceInternal(
                        conn, branchId, patientId, appointmentId, null,
                        List.of(item), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                        zero(initialPayment), paymentMode, referenceNo, actorUserId, true, deptId);
                conn.commit();
                return inv;
            } catch (Exception ex) {
                conn.rollback();
                if (ex instanceof ValidationException ve) throw ve;
                if (ex instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                    throw new ValidationException("Consultation invoice already exists for this appointment.");
                }
                throw new DatabaseException("Appointment consultation billing failed.", ex);
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to open database connection.", e);
        }
    }

    public Invoice createInvoiceAndRecordPayment(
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
            Integer actorUserId) {
        return createInvoiceWithTax(
                branchId, patientId, appointmentId, admissionId, items,
                discount, BigDecimal.ZERO, waivedAmount, initialPayment,
                paymentMode, referenceNo, actorUserId, null);
    }

    public Invoice createInvoiceWithTax(
            int branchId,
            int patientId,
            Integer appointmentId,
            Integer admissionId,
            List<InvoiceItem> items,
            BigDecimal discount,
            BigDecimal taxAmount,
            BigDecimal waivedAmount,
            BigDecimal initialPayment,
            PaymentMode paymentMode,
            String referenceNo,
            Integer actorUserId,
            Integer departmentId) {

        BillingRules.validate(items, zero(discount), zero(taxAmount), zero(waivedAmount),
                zero(initialPayment), paymentMode, referenceNo);
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Invoice invoice = createInvoiceInternal(conn,
                        branchId, patientId, appointmentId, admissionId,
                        items, discount, taxAmount, waivedAmount, initialPayment,
                        paymentMode, referenceNo, actorUserId, false, departmentId);
                conn.commit();
                return invoice;
            } catch (Exception ex) {
                try {
                    conn.rollback();
                    logger.warn("Rolled back billing transaction for patientId={} due to: {}", patientId, ex.getMessage());
                } catch (SQLException rollbackEx) {
                    logger.error("Failed to rollback transaction: {}", rollbackEx.getMessage());
                }
                if (ex instanceof ValidationException ve) {
                    throw ve;
                }
                if (ex instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                    throw new ValidationException("Duplicate invoice or payment reference.");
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

    public Invoice createInvoiceAndRecordPayment(
            Connection conn,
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
        return createInvoiceInternal(conn, branchId, patientId, appointmentId, admissionId,
                items, discount, BigDecimal.ZERO, waivedAmount, initialPayment,
                paymentMode, referenceNo, actorUserId, false, null, false);
    }

    public Invoice createPharmacyInvoiceInConnection(
            Connection conn,
            int branchId,
            int patientId,
            List<InvoiceItem> items,
            BigDecimal initialPayment,
            PaymentMode paymentMode,
            String referenceNo,
            Integer actorUserId,
            boolean prescriptionConfirmed) throws SQLException {
        return createInvoiceInternal(conn, branchId, patientId, null, null,
                items, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, initialPayment,
                paymentMode, referenceNo, actorUserId, false, null, prescriptionConfirmed);
    }

    public Invoice createPharmacyInvoiceWithPrescriptionCheck(
            int branchId,
            int patientId,
            List<InvoiceItem> items,
            BigDecimal initialPayment,
            PaymentMode paymentMode,
            String referenceNo,
            Integer actorUserId,
            boolean prescriptionConfirmed) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Invoice inv = createInvoiceInternal(conn, branchId, patientId, null, null,
                        items, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, initialPayment,
                        paymentMode, referenceNo, actorUserId, false, null, prescriptionConfirmed);
                conn.commit();
                return inv;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to create pharmacy invoice.", e);
        }
    }

    private Invoice createInvoiceInternal(
            Connection conn,
            int branchId,
            int patientId,
            Integer appointmentId,
            Integer admissionId,
            List<InvoiceItem> items,
            BigDecimal discount,
            BigDecimal taxAmount,
            BigDecimal waivedAmount,
            BigDecimal initialPayment,
            PaymentMode paymentMode,
            String referenceNo,
            Integer actorUserId,
            boolean isConsultationInvoice,
            Integer departmentId) throws SQLException {
        return createInvoiceInternal(conn, branchId, patientId, appointmentId, admissionId,
                items, discount, taxAmount, waivedAmount, initialPayment,
                paymentMode, referenceNo, actorUserId, isConsultationInvoice, departmentId, false);
    }

    private Invoice createInvoiceInternal(
            Connection conn,
            int branchId,
            int patientId,
            Integer appointmentId,
            Integer admissionId,
            List<InvoiceItem> items,
            BigDecimal discount,
            BigDecimal taxAmount,
            BigDecimal waivedAmount,
            BigDecimal initialPayment,
            PaymentMode paymentMode,
            String referenceNo,
            Integer actorUserId,
            boolean isConsultationInvoice,
            Integer departmentId,
            boolean prescriptionConfirmed) throws SQLException {

        if (branchId != 1) throw new ValidationException("Only branch 1 is supported.");
        BigDecimal safeDiscount = zero(discount);
        BigDecimal safeTax = zero(taxAmount);
        BigDecimal safeWaived = zero(waivedAmount);
        BigDecimal safePayment = zero(initialPayment);
        BigDecimal subtotal = BillingRules.validate(items, safeDiscount, safeTax, safeWaived, safePayment, paymentMode, referenceNo);

        for (InvoiceItem item : items) {
            if (item.getMedicineId() == null) continue;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT name, unit_price, is_active, prescription_required FROM medicines WHERE medicine_id = ? AND branch_id = ? FOR UPDATE")) {
                ps.setInt(1, item.getMedicineId());
                ps.setInt(2, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next() || !rs.getBoolean("is_active") || rs.getBigDecimal("unit_price").compareTo(item.getUnitPrice()) != 0)
                        throw new ValidationException("Medicine unavailable, inactive, or catalog price changed.");
                    if (rs.getBoolean("prescription_required") && !prescriptionConfirmed) {
                        throw new ValidationException("Medicine '" + rs.getString("name")
                                + "' requires a verified clinical prescription before dispensing.");
                    }
                    item.setDescription(rs.getString("name"));
                }
            }
        }
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM patients WHERE patient_id = ? AND branch_id = ?")) {
            ps.setInt(1, patientId);
            ps.setInt(2, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new ValidationException("Patient not found in this branch.");
            }
        }
        if (appointmentId != null && admissionId != null) {
            throw new ValidationException("Select either an OPD or IPD encounter.");
        }
        if (appointmentId != null) {
            validateEncounter(conn, "appointments", "appointment_id", appointmentId, patientId, branchId);
        }
        if (admissionId != null) {
            validateEncounter(conn, "ipd_admissions", "admission_id", admissionId, patientId, branchId);
        }

        BigDecimal netTotal = subtotal.subtract(safeDiscount).add(safeTax);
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
                + UUID.randomUUID().toString().replace("-", "");

        String insertInvoiceSql = """
                INSERT INTO invoices
                    (invoice_no, branch_id, patient_id, appointment_id, admission_id,
                     subtotal, discount, tax_amount, waived_amount, total_amount, paid_amount,
                     status, created_by, is_consultation_invoice, department_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING invoice_id, created_at
                """;

        String insertItemSql = """
                INSERT INTO invoice_items
                    (invoice_id, item_type, medicine_id, description, quantity, unit_price, line_total)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                RETURNING item_id
                """;

        int invoiceId;
        Timestamp createdTs;

        try (PreparedStatement ps = conn.prepareStatement(insertInvoiceSql)) {
            ps.setString(1, invoiceNo);
            ps.setInt(2, branchId);
            ps.setInt(3, patientId);
            if (appointmentId != null) ps.setInt(4, appointmentId); else ps.setNull(4, Types.INTEGER);
            if (admissionId != null) ps.setInt(5, admissionId); else ps.setNull(5, Types.INTEGER);
            ps.setBigDecimal(6, subtotal);
            ps.setBigDecimal(7, safeDiscount);
            ps.setBigDecimal(8, safeTax);
            ps.setBigDecimal(9, safeWaived);
            ps.setBigDecimal(10, netTotal);
            ps.setBigDecimal(11, safePayment);
            ps.setString(12, status.name());
            if (actorUserId != null) ps.setInt(13, actorUserId); else ps.setNull(13, Types.INTEGER);
            ps.setBoolean(14, isConsultationInvoice);
            if (departmentId != null) ps.setInt(15, departmentId); else ps.setNull(15, Types.INTEGER);

            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                invoiceId = rs.getInt("invoice_id");
                createdTs = rs.getTimestamp("created_at");
            }
        }

        try (PreparedStatement itemPs = conn.prepareStatement(insertItemSql)) {
            for (InvoiceItem item : items) {
                itemPs.setInt(1, invoiceId);
                itemPs.setString(2, item.getItemType());
                if (item.getMedicineId() != null) itemPs.setInt(3, item.getMedicineId());
                else itemPs.setNull(3, Types.INTEGER);
                itemPs.setString(4, item.getDescription());
                itemPs.setInt(5, item.getQuantity());
                itemPs.setBigDecimal(6, item.getUnitPrice());
                itemPs.setBigDecimal(7, item.getLineTotal());
                int itemId;
                try (ResultSet rs = itemPs.executeQuery()) {
                    rs.next();
                    itemId = rs.getInt("item_id");
                    item.setItemId(itemId);
                }

                if ("PHARMACY".equalsIgnoreCase(item.getItemType()) && item.getMedicineId() != null) {
                    allocateFefoAndDeduct(conn, branchId, invoiceId, invoiceNo, itemId, item, actorUserId);
                }
            }
        }

        if (safePayment.compareTo(BigDecimal.ZERO) > 0) {
            Integer openShiftId = findOpenShiftId(conn, branchId, actorUserId);
            String receiptNo = "RCPT-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                    + UUID.randomUUID().toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT);
            String insertPaymentSql = """
                    INSERT INTO payments (invoice_id, amount, payment_mode, reference_no, receipt_no, collected_by, shift_id, verification_status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, 'MANUALLY_VERIFIED')
                    """;
            try (PreparedStatement payPs = conn.prepareStatement(insertPaymentSql)) {
                payPs.setInt(1, invoiceId);
                payPs.setBigDecimal(2, safePayment);
                payPs.setString(3, paymentMode.name());
                payPs.setString(4, referenceNo == null ? null : referenceNo.trim());
                payPs.setString(5, receiptNo);
                if (actorUserId != null) payPs.setInt(6, actorUserId); else payPs.setNull(6, Types.INTEGER);
                if (openShiftId != null) payPs.setInt(7, openShiftId); else payPs.setNull(7, Types.INTEGER);
                payPs.executeUpdate();
            }
        }

        String auditSql = """
                INSERT INTO audit_logs (user_id, action, entity_type, entity_id, details)
                VALUES (?, 'CREATE_INVOICE', 'INVOICE', ?, ?)
                """;
        try (PreparedStatement auditPs = conn.prepareStatement(auditSql)) {
            if (actorUserId != null) auditPs.setInt(1, actorUserId);
            else auditPs.setNull(1, Types.INTEGER);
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
        invoice.setTaxAmount(safeTax);
        invoice.setWaivedAmount(safeWaived);
        invoice.setTotalAmount(netTotal);
        invoice.setPaidAmount(safePayment);
        invoice.setStatus(status);
        invoice.setCreatedBy(actorUserId);
        invoice.setConsultationInvoice(isConsultationInvoice);
        invoice.setDepartmentId(departmentId);
        invoice.setItems(items);
        if (createdTs != null) {
            invoice.setCreatedAt(createdTs.toLocalDateTime());
        }
        return invoice;
    }

    private Integer findOpenShiftId(Connection conn, int branchId, Integer actorUserId) throws SQLException {
        if (actorUserId == null) return null;
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT shift_id FROM cashier_shifts WHERE branch_id = ? AND cashier_user_id = ? AND status = 'OPEN'")) {
            ps.setInt(1, branchId);
            ps.setInt(2, actorUserId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : null;
            }
        }
    }

    private void allocateFefoAndDeduct(
            Connection conn, int branchId, int invoiceId, String invoiceNo,
            int itemId, InvoiceItem item, Integer actorUserId) throws SQLException {
        String selectBatchesSql = """
                SELECT batch_id, available_qty, selling_unit_price, purchase_unit_cost
                FROM medicine_batches
                WHERE branch_id = ? AND medicine_id = ?
                  AND status = 'AVAILABLE' AND available_qty > 0
                  AND NOT is_legacy_incomplete
                  AND expiry_date > CURRENT_DATE
                ORDER BY expiry_date ASC, batch_id ASC
                FOR UPDATE
                """;
        List<int[]> allocations = new ArrayList<>();
        List<BigDecimal[]> pricesAndCosts = new ArrayList<>();
        int remaining = item.getQuantity();

        try (PreparedStatement ps = conn.prepareStatement(selectBatchesSql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, item.getMedicineId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next() && remaining > 0) {
                    int batchId = rs.getInt("batch_id");
                    int avail = rs.getInt("available_qty");
                    int take = Math.min(avail, remaining);
                    BigDecimal sellPrice = rs.getBigDecimal("selling_unit_price");
                    BigDecimal buyCost = rs.getBigDecimal("purchase_unit_cost");
                    allocations.add(new int[] { batchId, take });
                    pricesAndCosts.add(new BigDecimal[] {
                            sellPrice != null ? sellPrice : item.getUnitPrice(),
                            buyCost
                    });
                    remaining -= take;
                }
            }
        }

        if (remaining > 0) {
            throw new ValidationException("Insufficient pharmacy stock for medicine ID "
                    + item.getMedicineId() + " (requested " + item.getQuantity() + ").");
        }

        for (int i = 0; i < allocations.size(); i++) {
            int batchId = allocations.get(i)[0];
            int take = allocations.get(i)[1];
            BigDecimal[] pc = pricesAndCosts.get(i);

            try (PreparedStatement ups = conn.prepareStatement(
                    "UPDATE medicine_batches SET available_qty = available_qty - ?, updated_at = CURRENT_TIMESTAMP WHERE batch_id = ? AND available_qty >= ?")) {
                ups.setInt(1, take);
                ups.setInt(2, batchId);
                ups.setInt(3, take);
                if (ups.executeUpdate() == 0) {
                    throw new ValidationException("Concurrent stock depletion on batch ID " + batchId);
                }
            }

            try (PreparedStatement aps = conn.prepareStatement("""
                    INSERT INTO invoice_batch_allocations (
                        invoice_item_id, invoice_id, medicine_id, batch_id, quantity, unit_price, unit_cost
                    ) VALUES (?, ?, ?, ?, ?, ?, ?)
                    """)) {
                aps.setInt(1, itemId);
                aps.setInt(2, invoiceId);
                aps.setInt(3, item.getMedicineId());
                aps.setInt(4, batchId);
                aps.setInt(5, take);
                aps.setBigDecimal(6, pc[0]);
                if (pc[1] == null) aps.setNull(7, Types.NUMERIC);
                else aps.setBigDecimal(7, pc[1]);
                aps.executeUpdate();
            }

            ProcurementRepository.insertMovement(conn, branchId, item.getMedicineId(), batchId,
                    StockMovementType.PHARMACY_SALE, "OUT", take,
                    "INVOICE", invoiceNo, "FEFO pharmacy dispensing", actorUserId);
        }

        PharmacyCatalogRepository.syncMedicineStockQty(conn, item.getMedicineId());
    }
}
