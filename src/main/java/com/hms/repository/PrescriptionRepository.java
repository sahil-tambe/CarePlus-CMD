package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.service.BillingService;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class PrescriptionRepository {

    public Prescription createDraft(Prescription rx, User actor, AuditRepository auditRepo) {
        String rxNo = "RX-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        rx.setPrescriptionNo(rxNo);

        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO prescriptions (
                            branch_id, prescription_no, patient_id, prescribing_doctor_id,
                            prescribed_by_user_id, encounter_id, appointment_id, admission_id,
                            status, version_no, clinician_instructions, follow_up_instructions
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', 1, ?, ?)
                        RETURNING prescription_id, created_at, updated_at
                        """)) {
                    ps.setInt(1, rx.getBranchId());
                    ps.setString(2, rxNo);
                    ps.setInt(3, rx.getPatientId());
                    ps.setInt(4, rx.getPrescribingDoctorId());
                    ps.setInt(5, actor.getUserId());
                    if (rx.getEncounterId() == null) ps.setNull(6, Types.INTEGER); else ps.setInt(6, rx.getEncounterId());
                    if (rx.getAppointmentId() == null) ps.setNull(7, Types.INTEGER); else ps.setInt(7, rx.getAppointmentId());
                    if (rx.getAdmissionId() == null) ps.setNull(8, Types.INTEGER); else ps.setInt(8, rx.getAdmissionId());
                    ps.setString(9, rx.getClinicianInstructions());
                    ps.setString(10, rx.getFollowUpInstructions());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            rx.setPrescriptionId(rs.getInt("prescription_id"));
                            rx.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                            rx.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }

                for (PrescriptionItem it : rx.getItems()) {
                    it.setPrescriptionId(rx.getPrescriptionId());
                    if (it.getMedicineId() != null) {
                        try (PreparedStatement ps = conn.prepareStatement(
                                "SELECT name FROM medicines WHERE medicine_id = ? AND branch_id = ?")) {
                            ps.setInt(1, it.getMedicineId());
                            ps.setInt(2, rx.getBranchId());
                            try (ResultSet rs = ps.executeQuery()) {
                                if (!rs.next()) throw new ResourceNotFoundException("Medicine not found: " + it.getMedicineId());
                                if (it.getMedicineNameSnapshot() == null || it.getMedicineNameSnapshot().isBlank()) {
                                    it.setMedicineNameSnapshot(rs.getString("name"));
                                }
                            }
                        }
                    }
                    try (PreparedStatement ps = conn.prepareStatement("""
                            INSERT INTO prescription_items (
                                prescription_id, medicine_id, medicine_name_snapshot, strength,
                                dosage_instructions, route, frequency, duration_text,
                                prescribed_qty, dispensed_qty, special_instructions, authorized_substitution_note
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)
                            RETURNING rx_item_id
                            """)) {
                        ps.setInt(1, rx.getPrescriptionId());
                        if (it.getMedicineId() == null) ps.setNull(2, Types.INTEGER); else ps.setInt(2, it.getMedicineId());
                        ps.setString(3, it.getMedicineNameSnapshot());
                        ps.setString(4, it.getStrength());
                        ps.setString(5, it.getDosageInstructions());
                        ps.setString(6, it.getRoute());
                        ps.setString(7, it.getFrequency());
                        ps.setString(8, it.getDurationText());
                        ps.setInt(9, it.getPrescribedQty());
                        ps.setString(10, it.getSpecialInstructions());
                        ps.setString(11, it.getAuthorizedSubstitutionNote());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) it.setRxItemId(rs.getInt("rx_item_id"));
                        }
                    }
                }

                if (auditRepo != null) {
                    auditRepo.insert(conn, rx.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.PRESCRIPTION_CREATED.name(), "PRESCRIPTION", rxNo,
                            AuditOutcome.SUCCESS, "patientId=" + rx.getPatientId() + ",items=" + rx.getItems().size());
                }
                conn.commit();
                return rx;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to create prescription.", e);
        }
    }

    public Prescription finalizePrescription(int branchId, int prescriptionId, User clinician, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Prescription rx = lockPrescription(conn, branchId, prescriptionId);
                if (!"DRAFT".equals(rx.getStatus())) {
                    throw new ValidationException("Only DRAFT prescriptions can be finalized (current: " + rx.getStatus() + ").");
                }
                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE prescriptions
                        SET status = 'FINALIZED', finalized_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                        WHERE prescription_id = ?
                        RETURNING finalized_at
                        """)) {
                    ps.setInt(1, prescriptionId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) rx.setFinalizedAt(rs.getObject("finalized_at", OffsetDateTime.class));
                    }
                }
                rx.setStatus("FINALIZED");
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, clinician.getUserId(), clinician.getUsername(),
                            AuditAction.PRESCRIPTION_FINALIZED.name(), "PRESCRIPTION", rx.getPrescriptionNo(),
                            AuditOutcome.SUCCESS, "patientId=" + rx.getPatientId());
                }
                conn.commit();
                return rx;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to finalize prescription.", e);
        }
    }

    public Prescription cancelPrescription(int branchId, int prescriptionId, String reason, User clinician, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Prescription rx = lockPrescription(conn, branchId, prescriptionId);
                if ("DISPENSED".equals(rx.getStatus()) || "PARTIALLY_DISPENSED".equals(rx.getStatus())) {
                    throw new ValidationException("Cannot cancel a prescription that has already been dispensed.");
                }
                if ("CANCELLED".equals(rx.getStatus())) {
                    throw new ValidationException("Prescription is already cancelled.");
                }
                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE prescriptions
                        SET status = 'CANCELLED', cancellation_reason = ?, updated_at = CURRENT_TIMESTAMP
                        WHERE prescription_id = ?
                        """)) {
                    ps.setString(1, reason);
                    ps.setInt(2, prescriptionId);
                    ps.executeUpdate();
                }
                rx.setStatus("CANCELLED");
                rx.setCancellationReason(reason);
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, clinician.getUserId(), clinician.getUsername(),
                            AuditAction.PRESCRIPTION_AMENDED.name(), "PRESCRIPTION", rx.getPrescriptionNo(),
                            AuditOutcome.SUCCESS, "cancelled");
                }
                conn.commit();
                return rx;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to cancel prescription.", e);
        }
    }

    public Invoice dispenseFromPrescription(
            int branchId, int prescriptionId, Map<Integer, Integer> rxItemQtyMap,
            BigDecimal initialPayment, PaymentMode mode, String refNo,
            User pharmacist, BillingService billingService, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Prescription rx = lockPrescription(conn, branchId, prescriptionId);
                if (!"FINALIZED".equals(rx.getStatus()) && !"PARTIALLY_DISPENSED".equals(rx.getStatus())) {
                    throw new ValidationException("Prescription " + rx.getPrescriptionNo()
                            + " is not eligible for dispensing (status=" + rx.getStatus() + ").");
                }

                List<InvoiceItem> invItems = new ArrayList<>();
                List<int[]> itemUpdates = new ArrayList<>(); // {rxItemId, medicineId, qty}

                for (Map.Entry<Integer, Integer> entry : rxItemQtyMap.entrySet()) {
                    int rxItemId = entry.getKey();
                    int qty = entry.getValue();
                    if (qty <= 0) throw new ValidationException("Dispense quantity must be positive.");

                    try (PreparedStatement ps = conn.prepareStatement("""
                            SELECT pi.medicine_id, pi.medicine_name_snapshot, pi.prescribed_qty, pi.dispensed_qty,
                                   m.unit_price
                            FROM prescription_items pi
                            LEFT JOIN medicines m ON pi.medicine_id = m.medicine_id
                            WHERE pi.rx_item_id = ? AND pi.prescription_id = ?
                            FOR UPDATE OF pi
                            """)) {
                        ps.setInt(1, rxItemId);
                        ps.setInt(2, prescriptionId);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) throw new ResourceNotFoundException("Prescription item not found: " + rxItemId);
                            Integer medId = rs.getObject("medicine_id", Integer.class);
                            if (medId == null) {
                                throw new ValidationException("Prescription item #" + rxItemId + " is not linked to a catalog medicine.");
                            }
                            int prescribed = rs.getInt("prescribed_qty");
                            int dispensed = rs.getInt("dispensed_qty");
                            if (dispensed + qty > prescribed) {
                                throw new ValidationException("Dispense quantity (" + qty + ") exceeds remaining prescribed quantity ("
                                        + (prescribed - dispensed) + ") for item #" + rxItemId);
                            }
                            InvoiceItem ii = new InvoiceItem();
                            ii.setItemType("PHARMACY");
                            ii.setMedicineId(medId);
                            ii.setDescription(rs.getString("medicine_name_snapshot"));
                            ii.setQuantity(qty);
                            ii.setUnitPrice(rs.getBigDecimal("unit_price"));
                            invItems.add(ii);
                            itemUpdates.add(new int[] { rxItemId, medId, qty });
                        }
                    }
                }

                if (invItems.isEmpty()) {
                    throw new ValidationException("Select at least one prescription item to dispense.");
                }

                Invoice inv = billingService.createPharmacyInvoiceInConnection(
                        conn, branchId, rx.getPatientId(), invItems,
                        initialPayment, mode, refNo, pharmacist.getUserId(), true);

                for (int[] upd : itemUpdates) {
                    try (PreparedStatement ps = conn.prepareStatement(
                            "UPDATE prescription_items SET dispensed_qty = dispensed_qty + ? WHERE rx_item_id = ?")) {
                        ps.setInt(1, upd[2]);
                        ps.setInt(2, upd[0]);
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = conn.prepareStatement("""
                            INSERT INTO prescription_dispense_logs (
                                branch_id, prescription_id, rx_item_id, invoice_id, medicine_id,
                                quantity_dispensed, dispensed_by, is_external_rx
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, FALSE)
                            """)) {
                        ps.setInt(1, branchId);
                        ps.setInt(2, prescriptionId);
                        ps.setInt(3, upd[0]);
                        ps.setInt(4, inv.getInvoiceId());
                        ps.setInt(5, upd[1]);
                        ps.setInt(6, upd[2]);
                        ps.setInt(7, pharmacist.getUserId());
                        ps.executeUpdate();
                    }
                }

                boolean allDone = false;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT BOOL_AND(dispensed_qty >= prescribed_qty) FROM prescription_items WHERE prescription_id = ?")) {
                    ps.setInt(1, prescriptionId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) allDone = rs.getBoolean(1);
                    }
                }
                String newStatus = allDone ? "DISPENSED" : "PARTIALLY_DISPENSED";
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE prescriptions SET status = ?, updated_at = CURRENT_TIMESTAMP WHERE prescription_id = ?")) {
                    ps.setString(1, newStatus);
                    ps.setInt(2, prescriptionId);
                    ps.executeUpdate();
                }

                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, pharmacist.getUserId(), pharmacist.getUsername(),
                            AuditAction.PRESCRIPTION_DISPENSED.name(), "PRESCRIPTION", rx.getPrescriptionNo(),
                            AuditOutcome.SUCCESS, "inv=" + inv.getInvoiceNo() + ",status=" + newStatus);
                }
                conn.commit();
                return inv;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to dispense prescription.", e);
        }
    }

    public List<Prescription> findByPatient(int branchId, int patientId) {
        String sql = "SELECT * FROM prescriptions WHERE branch_id = ? AND patient_id = ? ORDER BY created_at DESC";
        List<Prescription> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, patientId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapPrescription(rs));
            }
            for (Prescription rx : list) rx.setItems(findItems(conn, rx.getPrescriptionId()));
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load prescriptions.", e);
        }
    }

    public Optional<Prescription> findById(int branchId, int prescriptionId) {
        String sql = "SELECT * FROM prescriptions WHERE branch_id = ? AND prescription_id = ?";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, prescriptionId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                Prescription rx = mapPrescription(rs);
                rx.setItems(findItems(conn, rx.getPrescriptionId()));
                return Optional.of(rx);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load prescription.", e);
        }
    }

    private Prescription lockPrescription(Connection conn, int branchId, int prescriptionId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT * FROM prescriptions WHERE branch_id = ? AND prescription_id = ? FOR UPDATE")) {
            ps.setInt(1, branchId);
            ps.setInt(2, prescriptionId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new ResourceNotFoundException("Prescription not found: " + prescriptionId);
                Prescription rx = mapPrescription(rs);
                rx.setItems(findItems(conn, prescriptionId));
                return rx;
            }
        }
    }

    private List<PrescriptionItem> findItems(Connection conn, int prescriptionId) throws SQLException {
        List<PrescriptionItem> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT * FROM prescription_items WHERE prescription_id = ? ORDER BY rx_item_id")) {
            ps.setInt(1, prescriptionId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PrescriptionItem it = new PrescriptionItem();
                    it.setRxItemId(rs.getInt("rx_item_id"));
                    it.setPrescriptionId(rs.getInt("prescription_id"));
                    it.setMedicineId(rs.getObject("medicine_id", Integer.class));
                    it.setMedicineNameSnapshot(rs.getString("medicine_name_snapshot"));
                    it.setStrength(rs.getString("strength"));
                    it.setDosageInstructions(rs.getString("dosage_instructions"));
                    it.setRoute(rs.getString("route"));
                    it.setFrequency(rs.getString("frequency"));
                    it.setDurationText(rs.getString("duration_text"));
                    it.setPrescribedQty(rs.getInt("prescribed_qty"));
                    it.setDispensedQty(rs.getInt("dispensed_qty"));
                    it.setSpecialInstructions(rs.getString("special_instructions"));
                    it.setAuthorizedSubstitutionNote(rs.getString("authorized_substitution_note"));
                    list.add(it);
                }
            }
        }
        return list;
    }

    private Prescription mapPrescription(ResultSet rs) throws SQLException {
        Prescription rx = new Prescription();
        rx.setPrescriptionId(rs.getInt("prescription_id"));
        rx.setBranchId(rs.getInt("branch_id"));
        rx.setPrescriptionNo(rs.getString("prescription_no"));
        rx.setPatientId(rs.getInt("patient_id"));
        rx.setPrescribingDoctorId(rs.getInt("prescribing_doctor_id"));
        rx.setPrescribedByUserId(rs.getInt("prescribed_by_user_id"));
        rx.setEncounterId(rs.getObject("encounter_id", Integer.class));
        rx.setAppointmentId(rs.getObject("appointment_id", Integer.class));
        rx.setAdmissionId(rs.getObject("admission_id", Integer.class));
        rx.setStatus(rs.getString("status"));
        rx.setVersionNo(rs.getInt("version_no"));
        rx.setClinicianInstructions(rs.getString("clinician_instructions"));
        rx.setFollowUpInstructions(rs.getString("follow_up_instructions"));
        rx.setCancellationReason(rs.getString("cancellation_reason"));
        rx.setFinalizedAt(rs.getObject("finalized_at", OffsetDateTime.class));
        rx.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        rx.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return rx;
    }
}
