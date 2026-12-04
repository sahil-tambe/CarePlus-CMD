package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.*;

import java.sql.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class LaboratoryRepository {

    public List<LabTest> findActiveTests(int branchId) {
        String sql = "SELECT * FROM lab_tests WHERE branch_id = ? AND is_active = TRUE ORDER BY test_category, test_name";
        List<LabTest> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapTest(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load lab test catalog.", e);
        }
    }

    public LabTest createTest(LabTest t) {
        String sql = """
                INSERT INTO lab_tests (
                    branch_id, test_code, test_name, test_category, description,
                    specimen_type, price, department_id, turnaround_hours, reference_range_note, is_active
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE)
                RETURNING test_id, created_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, t.getBranchId());
            ps.setString(2, t.getTestCode().trim().toUpperCase());
            ps.setString(3, t.getTestName().trim());
            ps.setString(4, t.getTestCategory().trim().toUpperCase());
            ps.setString(5, t.getDescription());
            ps.setString(6, t.getSpecimenType());
            ps.setBigDecimal(7, t.getPrice());
            if (t.getDepartmentId() == null) ps.setNull(8, Types.INTEGER); else ps.setInt(8, t.getDepartmentId());
            ps.setInt(9, t.getTurnaroundHours());
            ps.setString(10, t.getReferenceRangeNote());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    t.setTestId(rs.getInt("test_id"));
                    t.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                    t.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                }
            }
            return t;
        } catch (SQLException e) {
            if ("23505".equals(e.getSQLState())) {
                throw new ValidationException("Duplicate lab test code.");
            }
            throw new DatabaseException("Failed to create lab test.", e);
        }
    }

    public LabOrder createOrder(LabOrder order, List<Integer> testIds, User actor, AuditRepository auditRepo) {
        String orderNo = "LAB-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        order.setOrderNo(orderNo);
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO lab_orders (
                            branch_id, order_no, patient_id, ordering_doctor_id, ordered_by_user_id,
                            encounter_id, admission_id, priority, clinical_instructions, status
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'ORDERED')
                        RETURNING order_id, ordered_at, updated_at
                        """)) {
                    ps.setInt(1, order.getBranchId());
                    ps.setString(2, orderNo);
                    ps.setInt(3, order.getPatientId());
                    ps.setInt(4, order.getOrderingDoctorId());
                    ps.setInt(5, actor.getUserId());
                    if (order.getEncounterId() == null) ps.setNull(6, Types.INTEGER); else ps.setInt(6, order.getEncounterId());
                    if (order.getAdmissionId() == null) ps.setNull(7, Types.INTEGER); else ps.setInt(7, order.getAdmissionId());
                    ps.setString(8, order.getPriority());
                    ps.setString(9, order.getClinicalInstructions());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            order.setOrderId(rs.getInt("order_id"));
                            order.setOrderedAt(rs.getObject("ordered_at", OffsetDateTime.class));
                            order.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }

                for (int testId : testIds) {
                    LabTest test;
                    try (PreparedStatement ps = conn.prepareStatement(
                            "SELECT * FROM lab_tests WHERE test_id = ? AND branch_id = ? AND is_active = TRUE")) {
                        ps.setInt(1, testId);
                        ps.setInt(2, order.getBranchId());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) throw new ResourceNotFoundException("Active lab test not found: " + testId);
                            test = mapTest(rs);
                        }
                    }
                    LabOrderItem item = new LabOrderItem();
                    item.setOrderId(order.getOrderId());
                    item.setTestId(testId);
                    item.setTestNameSnapshot(test.getTestName());
                    item.setPriceSnapshot(test.getPrice());
                    try (PreparedStatement ps = conn.prepareStatement("""
                            INSERT INTO lab_order_items (order_id, test_id, test_name_snapshot, price_snapshot, status)
                            VALUES (?, ?, ?, ?, 'ORDERED')
                            RETURNING order_item_id
                            """)) {
                        ps.setInt(1, order.getOrderId());
                        ps.setInt(2, testId);
                        ps.setString(3, test.getTestName());
                        ps.setBigDecimal(4, test.getPrice());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) item.setOrderItemId(rs.getInt("order_item_id"));
                        }
                    }
                    order.getItems().add(item);
                }

                if (auditRepo != null) {
                    auditRepo.insert(conn, order.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.LAB_ORDER_CREATED.name(), "LAB_ORDER", orderNo,
                            AuditOutcome.SUCCESS, "patientId=" + order.getPatientId() + ",tests=" + testIds.size());
                }
                conn.commit();
                return order;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to create lab order.", e);
        }
    }

    public LabSpecimen collectSpecimen(
            int branchId, int orderId, int patientId, String specimenType,
            Integer recollectionOfId, User actor, AuditRepository auditRepo) {
        String specNo = "SPEC-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT patient_id, status FROM lab_orders WHERE branch_id = ? AND order_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, orderId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Lab order not found.");
                        if (rs.getInt("patient_id") != patientId) {
                            throw new ValidationException("Specimen patient ID does not match lab order patient.");
                        }
                        if ("CANCELLED".equals(rs.getString("status"))) {
                            throw new ValidationException("Cannot collect specimen for a cancelled lab order.");
                        }
                    }
                }

                LabSpecimen sp = new LabSpecimen();
                sp.setBranchId(branchId);
                sp.setSpecimenNo(specNo);
                sp.setOrderId(orderId);
                sp.setPatientId(patientId);
                sp.setSpecimenType(specimenType);
                sp.setCollectedBy(actor.getUserId());
                sp.setStatus("COLLECTED");
                sp.setRecollectionOfSpecimenId(recollectionOfId);

                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO lab_specimens (
                            branch_id, specimen_no, order_id, patient_id, specimen_type,
                            collected_by, status, recollection_of_specimen_id
                        ) VALUES (?, ?, ?, ?, ?, ?, 'COLLECTED', ?)
                        RETURNING specimen_id, collected_at
                        """)) {
                    ps.setInt(1, branchId);
                    ps.setString(2, specNo);
                    ps.setInt(3, orderId);
                    ps.setInt(4, patientId);
                    ps.setString(5, specimenType);
                    ps.setInt(6, actor.getUserId());
                    if (recollectionOfId == null) ps.setNull(7, Types.INTEGER); else ps.setInt(7, recollectionOfId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            sp.setSpecimenId(rs.getInt("specimen_id"));
                            sp.setCollectedAt(rs.getObject("collected_at", OffsetDateTime.class));
                        }
                    }
                }

                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE lab_orders SET status = 'SAMPLE_COLLECTED', updated_at = CURRENT_TIMESTAMP WHERE order_id = ?")) {
                    ps.setInt(1, orderId);
                    ps.executeUpdate();
                }

                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.SPECIMEN_COLLECTED.name(), "LAB_SPECIMEN", specNo,
                            AuditOutcome.SUCCESS, "orderId=" + orderId);
                }
                conn.commit();
                return sp;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to record specimen collection.", e);
        }
    }

    public LabSpecimen updateSpecimenStatus(
            int branchId, int specimenId, boolean accept, String rejectionReason, User actor) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                LabSpecimen sp;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM lab_specimens WHERE branch_id = ? AND specimen_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, specimenId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Specimen not found.");
                        sp = mapSpecimen(rs);
                    }
                }
                String newStatus = accept ? "RECEIVED" : "REJECTED";
                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE lab_specimens
                        SET status = ?, received_at = CURRENT_TIMESTAMP, received_by = ?, rejection_reason = ?
                        WHERE specimen_id = ?
                        RETURNING received_at
                        """)) {
                    ps.setString(1, newStatus);
                    ps.setInt(2, actor.getUserId());
                    ps.setString(3, accept ? null : rejectionReason);
                    ps.setInt(4, specimenId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) sp.setReceivedAt(rs.getObject("received_at", OffsetDateTime.class));
                    }
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE lab_orders SET status = ?, updated_at = CURRENT_TIMESTAMP WHERE order_id = ?")) {
                    ps.setString(1, accept ? "IN_PROCESS" : "SAMPLE_PENDING");
                    ps.setInt(2, sp.getOrderId());
                    ps.executeUpdate();
                }
                sp.setStatus(newStatus);
                sp.setReceivedBy(actor.getUserId());
                sp.setRejectionReason(accept ? null : rejectionReason);
                conn.commit();
                return sp;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to update specimen status.", e);
        }
    }

    public LabResult enterResult(LabResult res, User tech, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement("""
                        SELECT order_id, test_id FROM lab_order_items WHERE order_item_id = ?
                        """)) {
                    ps.setInt(1, res.getOrderItemId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Lab order item not found.");
                        res.setOrderId(rs.getInt("order_id"));
                        res.setTestId(rs.getInt("test_id"));
                    }
                }

                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO lab_results (
                            branch_id, order_id, order_item_id, test_id, result_value, result_type,
                            unit, applicable_reference_range, range_flag, lab_comments, status, version_no, entered_by
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', 1, ?)
                        RETURNING result_id, entered_at
                        """)) {
                    ps.setInt(1, res.getBranchId());
                    ps.setInt(2, res.getOrderId());
                    ps.setInt(3, res.getOrderItemId());
                    ps.setInt(4, res.getTestId());
                    ps.setString(5, res.getResultValue());
                    ps.setString(6, res.getResultType());
                    ps.setString(7, res.getUnit());
                    ps.setString(8, res.getApplicableReferenceRange());
                    ps.setString(9, res.getRangeFlag());
                    ps.setString(10, res.getLabComments());
                    ps.setInt(11, tech.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            res.setResultId(rs.getInt("result_id"));
                            res.setEnteredAt(rs.getObject("entered_at", OffsetDateTime.class));
                        }
                    }
                }

                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE lab_orders SET status = 'RESULT_ENTERED', updated_at = CURRENT_TIMESTAMP WHERE order_id = ?")) {
                    ps.setInt(1, res.getOrderId());
                    ps.executeUpdate();
                }

                if (auditRepo != null) {
                    auditRepo.insert(conn, res.getBranchId(), tech.getUserId(), tech.getUsername(),
                            AuditAction.LAB_RESULT_ENTERED.name(), "LAB_RESULT", String.valueOf(res.getResultId()),
                            AuditOutcome.SUCCESS, "orderId=" + res.getOrderId());
                }
                conn.commit();
                return res;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to enter lab result.", e);
        }
    }

    public LabResult verifyResult(int branchId, int resultId, User verifier, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                boolean requireIndependent = true;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT require_independent_verifier FROM lab_config WHERE branch_id = ?")) {
                    ps.setInt(1, branchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) requireIndependent = rs.getBoolean(1);
                    }
                }

                LabResult cur;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM lab_results WHERE branch_id = ? AND result_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, resultId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Lab result not found.");
                        cur = mapResult(rs);
                    }
                }
                if (!"DRAFT".equals(cur.getStatus())) {
                    throw new ValidationException("Only DRAFT results can be verified (current: " + cur.getStatus() + ").");
                }
                if (requireIndependent && cur.getEnteredBy() == verifier.getUserId()) {
                    throw new ValidationException("Independent verification required: result entry employee cannot verify their own result.");
                }

                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE lab_results
                        SET status = 'VERIFIED', verified_by = ?, verified_at = CURRENT_TIMESTAMP
                        WHERE result_id = ?
                        RETURNING verified_at
                        """)) {
                    ps.setInt(1, verifier.getUserId());
                    ps.setInt(2, resultId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) cur.setVerifiedAt(rs.getObject("verified_at", OffsetDateTime.class));
                    }
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE lab_orders SET status = 'VERIFIED', updated_at = CURRENT_TIMESTAMP WHERE order_id = ?")) {
                    ps.setInt(1, cur.getOrderId());
                    ps.executeUpdate();
                }

                cur.setStatus("VERIFIED");
                cur.setVerifiedBy(verifier.getUserId());
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, verifier.getUserId(), verifier.getUsername(),
                            AuditAction.LAB_RESULT_VERIFIED.name(), "LAB_RESULT", String.valueOf(resultId),
                            AuditOutcome.SUCCESS, "orderId=" + cur.getOrderId());
                }
                conn.commit();
                return cur;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to verify lab result.", e);
        }
    }

    public LabOrder releaseOrderReport(int branchId, int orderId, User verifier, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                LabOrder order;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM lab_orders WHERE branch_id = ? AND order_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, orderId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Lab order not found.");
                        order = mapOrder(rs);
                    }
                }
                int unverifiedCount = 0;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT COUNT(*) FROM lab_results WHERE order_id = ? AND status = 'DRAFT'")) {
                    ps.setInt(1, orderId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) unverifiedCount = rs.getInt(1);
                    }
                }
                int totalRes = 0;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT COUNT(*) FROM lab_results WHERE order_id = ? AND status IN ('VERIFIED','RELEASED')")) {
                    ps.setInt(1, orderId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) totalRes = rs.getInt(1);
                    }
                }
                if (unverifiedCount > 0 || totalRes == 0) {
                    throw new ValidationException("Cannot release report: unverified or missing lab results.");
                }

                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE lab_results
                        SET status = 'RELEASED', released_by = ?, released_at = COALESCE(released_at, CURRENT_TIMESTAMP)
                        WHERE order_id = ? AND status = 'VERIFIED'
                        """)) {
                    ps.setInt(1, verifier.getUserId());
                    ps.setInt(2, orderId);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE lab_orders SET status = 'RELEASED', updated_at = CURRENT_TIMESTAMP WHERE order_id = ?")) {
                    ps.setInt(1, orderId);
                    ps.executeUpdate();
                }
                order.setStatus("RELEASED");
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, verifier.getUserId(), verifier.getUsername(),
                            AuditAction.LAB_REPORT_RELEASED.name(), "LAB_ORDER", order.getOrderNo(),
                            AuditOutcome.SUCCESS, "released");
                }
                conn.commit();
                return order;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to release lab report.", e);
        }
    }

    public LabResult amendVerifiedResult(
            int branchId, int parentResultId, String newValue, String unit,
            String reason, User verifier, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                LabResult parent;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM lab_results WHERE branch_id = ? AND result_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, parentResultId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Lab result not found.");
                        parent = mapResult(rs);
                    }
                }
                if ("DRAFT".equals(parent.getStatus())) {
                    throw new ValidationException("Draft results do not require formal amendment.");
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE lab_results SET status = 'AMENDED' WHERE result_id = ?")) {
                    ps.setInt(1, parentResultId);
                    ps.executeUpdate();
                }

                LabResult next = new LabResult();
                next.setBranchId(branchId);
                next.setOrderId(parent.getOrderId());
                next.setOrderItemId(parent.getOrderItemId());
                next.setTestId(parent.getTestId());
                next.setResultValue(newValue);
                next.setResultType(parent.getResultType());
                next.setUnit(unit != null ? unit : parent.getUnit());
                next.setApplicableReferenceRange(parent.getApplicableReferenceRange());
                next.setStatus("VERIFIED");
                next.setVersionNo(parent.getVersionNo() + 1);
                next.setEnteredBy(verifier.getUserId());
                next.setVerifiedBy(verifier.getUserId());
                next.setAmendmentReason(reason);
                next.setParentResultId(parentResultId);

                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO lab_results (
                            branch_id, order_id, order_item_id, test_id, result_value, result_type,
                            unit, applicable_reference_range, status, version_no, entered_by,
                            verified_by, verified_at, amendment_reason, parent_result_id
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'VERIFIED', ?, ?, ?, CURRENT_TIMESTAMP, ?, ?)
                        RETURNING result_id, entered_at, verified_at
                        """)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, next.getOrderId());
                    ps.setInt(3, next.getOrderItemId());
                    ps.setInt(4, next.getTestId());
                    ps.setString(5, next.getResultValue());
                    ps.setString(6, next.getResultType());
                    ps.setString(7, next.getUnit());
                    ps.setString(8, next.getApplicableReferenceRange());
                    ps.setInt(9, next.getVersionNo());
                    ps.setInt(10, verifier.getUserId());
                    ps.setInt(11, verifier.getUserId());
                    ps.setString(12, reason);
                    ps.setInt(13, parentResultId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            next.setResultId(rs.getInt("result_id"));
                            next.setEnteredAt(rs.getObject("entered_at", OffsetDateTime.class));
                            next.setVerifiedAt(rs.getObject("verified_at", OffsetDateTime.class));
                        }
                    }
                }
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, verifier.getUserId(), verifier.getUsername(),
                            AuditAction.LAB_RESULT_VERIFIED.name(), "LAB_RESULT", String.valueOf(next.getResultId()),
                            AuditOutcome.SUCCESS, "amendedParent=" + parentResultId + ",v=" + next.getVersionNo());
                }
                conn.commit();
                return next;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to amend lab result.", e);
        }
    }

    public List<LabOrder> findOrders(int branchId, Integer patientId, boolean onlyPending) {
        StringBuilder sql = new StringBuilder("SELECT * FROM lab_orders WHERE branch_id = ?");
        if (patientId != null) sql.append(" AND patient_id = ?");
        if (onlyPending) sql.append(" AND status NOT IN ('RELEASED', 'CANCELLED')");
        sql.append(" ORDER BY ordered_at DESC LIMIT 50");
        List<LabOrder> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            ps.setInt(idx++, branchId);
            if (patientId != null) ps.setInt(idx, patientId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapOrder(rs));
            }
            for (LabOrder o : list) o.setItems(findOrderItems(conn, o.getOrderId()));
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load lab orders.", e);
        }
    }

    public List<LabResult> findResultsByOrder(int branchId, int orderId) {
        String sql = "SELECT * FROM lab_results WHERE branch_id = ? AND order_id = ? ORDER BY order_item_id, version_no DESC";
        List<LabResult> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapResult(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load lab results.", e);
        }
    }

    private List<LabOrderItem> findOrderItems(Connection conn, int orderId) throws SQLException {
        List<LabOrderItem> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM lab_order_items WHERE order_id = ? ORDER BY order_item_id")) {
            ps.setInt(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    LabOrderItem it = new LabOrderItem();
                    it.setOrderItemId(rs.getInt("order_item_id"));
                    it.setOrderId(rs.getInt("order_id"));
                    it.setTestId(rs.getInt("test_id"));
                    it.setTestNameSnapshot(rs.getString("test_name_snapshot"));
                    it.setPriceSnapshot(rs.getBigDecimal("price_snapshot"));
                    it.setStatus(rs.getString("status"));
                    list.add(it);
                }
            }
        }
        return list;
    }

    private LabTest mapTest(ResultSet rs) throws SQLException {
        LabTest t = new LabTest();
        t.setTestId(rs.getInt("test_id"));
        t.setBranchId(rs.getInt("branch_id"));
        t.setTestCode(rs.getString("test_code"));
        t.setTestName(rs.getString("test_name"));
        t.setTestCategory(rs.getString("test_category"));
        t.setDescription(rs.getString("description"));
        t.setSpecimenType(rs.getString("specimen_type"));
        t.setPrice(rs.getBigDecimal("price"));
        t.setDepartmentId(rs.getObject("department_id", Integer.class));
        t.setTurnaroundHours(rs.getInt("turnaround_hours"));
        t.setServiceId(rs.getObject("service_id", Integer.class));
        t.setReferenceRangeNote(rs.getString("reference_range_note"));
        t.setActive(rs.getBoolean("is_active"));
        t.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        t.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return t;
    }

    private LabOrder mapOrder(ResultSet rs) throws SQLException {
        LabOrder o = new LabOrder();
        o.setOrderId(rs.getInt("order_id"));
        o.setBranchId(rs.getInt("branch_id"));
        o.setOrderNo(rs.getString("order_no"));
        o.setPatientId(rs.getInt("patient_id"));
        o.setOrderingDoctorId(rs.getInt("ordering_doctor_id"));
        o.setOrderedByUserId(rs.getInt("ordered_by_user_id"));
        o.setEncounterId(rs.getObject("encounter_id", Integer.class));
        o.setAdmissionId(rs.getObject("admission_id", Integer.class));
        o.setPriority(rs.getString("priority"));
        o.setClinicalInstructions(rs.getString("clinical_instructions"));
        o.setStatus(rs.getString("status"));
        o.setInvoiceId(rs.getObject("invoice_id", Integer.class));
        o.setOrderedAt(rs.getObject("ordered_at", OffsetDateTime.class));
        o.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return o;
    }

    private LabSpecimen mapSpecimen(ResultSet rs) throws SQLException {
        LabSpecimen s = new LabSpecimen();
        s.setSpecimenId(rs.getInt("specimen_id"));
        s.setBranchId(rs.getInt("branch_id"));
        s.setSpecimenNo(rs.getString("specimen_no"));
        s.setOrderId(rs.getInt("order_id"));
        s.setPatientId(rs.getInt("patient_id"));
        s.setSpecimenType(rs.getString("specimen_type"));
        s.setCollectedAt(rs.getObject("collected_at", OffsetDateTime.class));
        s.setCollectedBy(rs.getInt("collected_by"));
        s.setReceivedAt(rs.getObject("received_at", OffsetDateTime.class));
        s.setReceivedBy(rs.getObject("received_by", Integer.class));
        s.setStatus(rs.getString("status"));
        s.setRejectionReason(rs.getString("rejection_reason"));
        s.setRecollectionOfSpecimenId(rs.getObject("recollection_of_specimen_id", Integer.class));
        return s;
    }

    private LabResult mapResult(ResultSet rs) throws SQLException {
        LabResult r = new LabResult();
        r.setResultId(rs.getInt("result_id"));
        r.setBranchId(rs.getInt("branch_id"));
        r.setOrderId(rs.getInt("order_id"));
        r.setOrderItemId(rs.getInt("order_item_id"));
        r.setTestId(rs.getInt("test_id"));
        r.setResultValue(rs.getString("result_value"));
        r.setResultType(rs.getString("result_type"));
        r.setUnit(rs.getString("unit"));
        r.setApplicableReferenceRange(rs.getString("applicable_reference_range"));
        r.setRangeFlag(rs.getString("range_flag"));
        r.setLabComments(rs.getString("lab_comments"));
        r.setStatus(rs.getString("status"));
        r.setVersionNo(rs.getInt("version_no"));
        r.setEnteredBy(rs.getInt("entered_by"));
        r.setEnteredAt(rs.getObject("entered_at", OffsetDateTime.class));
        r.setVerifiedBy(rs.getObject("verified_by", Integer.class));
        r.setVerifiedAt(rs.getObject("verified_at", OffsetDateTime.class));
        r.setReleasedBy(rs.getObject("released_by", Integer.class));
        r.setReleasedAt(rs.getObject("released_at", OffsetDateTime.class));
        r.setAmendmentReason(rs.getString("amendment_reason"));
        r.setParentResultId(rs.getObject("parent_result_id", Integer.class));
        return r;
    }
}
