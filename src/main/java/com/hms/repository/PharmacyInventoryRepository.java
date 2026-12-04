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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class PharmacyInventoryRepository {

    public List<StockMovement> findStockMovements(int branchId, Integer medicineId, int limit) {
        String sql = medicineId == null
                ? "SELECT * FROM stock_movements WHERE branch_id = ? ORDER BY created_at DESC, movement_id DESC LIMIT ?"
                : "SELECT * FROM stock_movements WHERE branch_id = ? AND medicine_id = ? ORDER BY created_at DESC, movement_id DESC LIMIT ?";
        List<StockMovement> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            if (medicineId != null) {
                ps.setInt(2, medicineId);
                ps.setInt(3, Math.max(1, Math.min(limit, 200)));
            } else {
                ps.setInt(2, Math.max(1, Math.min(limit, 200)));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapMovement(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load stock movement history.", e);
        }
    }

    public MedicineReturn processPatientReturn(
            int branchId, int invoiceId, int batchId, int qty, String reason,
            String inspectionOutcome, boolean restockRequested, boolean restockAuthorized,
            Integer approvalRequestId, User actor, AuditRepository auditRepo) {
        String retNo = "RET-PT-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Verify sold quantity on this invoice & batch
                int soldQty = 0;
                int medicineId = 0;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT medicine_id, COALESCE(SUM(quantity), 0) AS sold FROM invoice_batch_allocations WHERE invoice_id = ? AND batch_id = ? GROUP BY medicine_id")) {
                    ps.setInt(1, invoiceId);
                    ps.setInt(2, batchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            medicineId = rs.getInt("medicine_id");
                            soldQty = rs.getInt("sold");
                        }
                    }
                }
                if (soldQty <= 0) {
                    throw new ValidationException("No dispensed allocation found for invoice ID " + invoiceId + " and batch ID " + batchId);
                }

                int alreadyReturned = 0;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT COALESCE(SUM(quantity), 0) FROM medicine_returns WHERE invoice_id = ? AND batch_id = ? AND return_type = 'PATIENT_RETURN'")) {
                    ps.setInt(1, invoiceId);
                    ps.setInt(2, batchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) alreadyReturned = rs.getInt(1);
                    }
                }
                if (alreadyReturned + qty > soldQty) {
                    throw new ValidationException("Return quantity exceeds remaining eligible sold quantity (sold="
                            + soldQty + ", alreadyReturned=" + alreadyReturned + ").");
                }

                MedicineBatch batch;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM medicine_batches WHERE branch_id = ? AND batch_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, batchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Batch not found.");
                        batch = PharmacyCatalogRepository.mapBatch(rs);
                    }
                }

                boolean canRestock = restockRequested && restockAuthorized
                        && "INTACT_SEALED".equalsIgnoreCase(inspectionOutcome)
                        && batch.getStatus() != BatchStatus.EXPIRED
                        && batch.getStatus() != BatchStatus.RECALLED
                        && batch.getStatus() != BatchStatus.DAMAGED
                        && batch.getExpiryDate() != null
                        && batch.getExpiryDate().isAfter(LocalDate.now());

                int targetBatchId;
                if (canRestock) {
                    try (PreparedStatement ps = conn.prepareStatement(
                            "UPDATE medicine_batches SET available_qty = available_qty + ?, status = 'AVAILABLE', updated_at = CURRENT_TIMESTAMP WHERE batch_id = ?")) {
                        ps.setInt(1, qty);
                        ps.setInt(2, batchId);
                        ps.executeUpdate();
                    }
                    targetBatchId = batchId;
                } else {
                    // Default returned medicine to a QUARANTINED batch so it cannot be sold
                    try (PreparedStatement ps = conn.prepareStatement("""
                            INSERT INTO medicine_batches (
                                branch_id, medicine_id, supplier_id, manufacturer_batch_no,
                                manufacturing_date, expiry_date, received_qty, available_qty,
                                purchase_unit_cost, selling_unit_price, mrp, received_date,
                                storage_location, status, is_legacy_incomplete, quarantine_reason
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_DATE, 'QUARANTINE-RETURNS', 'QUARANTINED', FALSE, ?)
                            RETURNING batch_id
                            """)) {
                        ps.setInt(1, branchId);
                        ps.setInt(2, medicineId);
                        if (batch.getSupplierId() == null) ps.setNull(3, Types.INTEGER);
                        else ps.setInt(3, batch.getSupplierId());
                        ps.setString(4, batch.getManufacturerBatchNo() + "-RET");
                        if (batch.getManufacturingDate() == null) ps.setNull(5, Types.DATE);
                        else ps.setDate(5, Date.valueOf(batch.getManufacturingDate()));
                        if (batch.getExpiryDate() == null) ps.setNull(6, Types.DATE);
                        else ps.setDate(6, Date.valueOf(batch.getExpiryDate()));
                        ps.setInt(7, qty);
                        ps.setInt(8, qty);
                        if (batch.getPurchaseUnitCost() == null) ps.setNull(9, Types.NUMERIC);
                        else ps.setBigDecimal(9, batch.getPurchaseUnitCost());
                        ps.setBigDecimal(10, batch.getSellingUnitPrice());
                        if (batch.getMrp() == null) ps.setNull(11, Types.NUMERIC);
                        else ps.setBigDecimal(11, batch.getMrp());
                        ps.setString(12, "Patient return (" + inspectionOutcome + "): " + reason);
                        try (ResultSet rs = ps.executeQuery()) {
                            rs.next();
                            targetBatchId = rs.getInt("batch_id");
                        }
                    }
                }

                ProcurementRepository.insertMovement(conn, branchId, medicineId, targetBatchId,
                        StockMovementType.PATIENT_RETURN, "IN", qty,
                        "MEDICINE_RETURN", retNo, reason, actor.getUserId());
                PharmacyCatalogRepository.syncMedicineStockQty(conn, medicineId);

                MedicineReturn mr = insertReturnRecord(conn, branchId, retNo, "PATIENT_RETURN",
                        invoiceId, batchId, medicineId, null, qty, reason,
                        inspectionOutcome, canRestock, approvalRequestId, actor.getUserId());

                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.MEDICINE_RETURN_PROCESSED.name(), "MEDICINE_RETURN", retNo,
                            AuditOutcome.SUCCESS, "batchId=" + batchId + ",qty=" + qty + ",restocked=" + canRestock);
                }
                conn.commit();
                return mr;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to process patient medicine return.", e);
        }
    }

    public MedicineReturn processSupplierReturn(
            int branchId, int supplierId, int batchId, int qty, String reason,
            User actor, AuditRepository auditRepo) {
        String retNo = "RET-SUP-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                MedicineBatch batch;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM medicine_batches WHERE branch_id = ? AND batch_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, batchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Batch not found.");
                        batch = PharmacyCatalogRepository.mapBatch(rs);
                    }
                }
                if (batch.getSupplierId() != null && batch.getSupplierId() != supplierId) {
                    throw new ValidationException("Batch belongs to a different supplier.");
                }
                if (batch.getAvailableQty() < qty) {
                    throw new ValidationException("Insufficient batch quantity available for supplier return (available="
                            + batch.getAvailableQty() + ").");
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE medicine_batches SET available_qty = available_qty - ?, updated_at = CURRENT_TIMESTAMP WHERE batch_id = ?")) {
                    ps.setInt(1, qty);
                    ps.setInt(2, batchId);
                    ps.executeUpdate();
                }

                ProcurementRepository.insertMovement(conn, branchId, batch.getMedicineId(), batchId,
                        StockMovementType.SUPPLIER_RETURN, "OUT", qty,
                        "SUPPLIER_RETURN", retNo, reason, actor.getUserId());
                PharmacyCatalogRepository.syncMedicineStockQty(conn, batch.getMedicineId());

                // Credit open supplier invoice if purchase cost is known and open invoice exists
                if (batch.getPurchaseUnitCost() != null) {
                    BigDecimal creditAmt = batch.getPurchaseUnitCost().multiply(BigDecimal.valueOf(qty));
                    try (PreparedStatement ps = conn.prepareStatement("""
                            SELECT supplier_invoice_id, total_amount, paid_amount, credit_amount
                            FROM supplier_invoices
                            WHERE branch_id = ? AND supplier_id = ?
                              AND total_amount - paid_amount - credit_amount > 0
                            ORDER BY created_at DESC LIMIT 1 FOR UPDATE
                            """)) {
                        ps.setInt(1, branchId);
                        ps.setInt(2, supplierId);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                int invId = rs.getInt("supplier_invoice_id");
                                BigDecimal due = rs.getBigDecimal("total_amount")
                                        .subtract(rs.getBigDecimal("paid_amount"))
                                        .subtract(rs.getBigDecimal("credit_amount"));
                                BigDecimal apply = creditAmt.min(due);
                                BigDecimal newCredit = rs.getBigDecimal("credit_amount").add(apply);
                                String st = apply.compareTo(due) >= 0 ? "CREDITED" : "PARTIAL";
                                try (PreparedStatement ups = conn.prepareStatement(
                                        "UPDATE supplier_invoices SET credit_amount = ?, status = ? WHERE supplier_invoice_id = ?")) {
                                    ups.setBigDecimal(1, newCredit);
                                    ups.setString(2, st);
                                    ups.setInt(3, invId);
                                    ups.executeUpdate();
                                }
                            }
                        }
                    }
                }

                MedicineReturn mr = insertReturnRecord(conn, branchId, retNo, "SUPPLIER_RETURN",
                        null, batchId, batch.getMedicineId(), supplierId, qty, reason,
                        "SUPPLIER_RETURNED", false, null, actor.getUserId());

                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.SUPPLIER_RETURN_PROCESSED.name(), "SUPPLIER_RETURN", retNo,
                            AuditOutcome.SUCCESS, "supplierId=" + supplierId + ",batchId=" + batchId + ",qty=" + qty);
                }
                conn.commit();
                return mr;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to process supplier return.", e);
        }
    }

    public StockAdjustment requestStockAdjustment(
            int branchId, int batchId, int countedQty, String reasonCode, String reasonDetails,
            User requester, AuditRepository auditRepo) {
        String adjNo = "ADJ-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                MedicineBatch batch;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM medicine_batches WHERE branch_id = ? AND batch_id = ?")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, batchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Batch not found.");
                        batch = PharmacyCatalogRepository.mapBatch(rs);
                    }
                }
                int expected = batch.getAvailableQty();
                int diff = countedQty - expected;

                StockAdjustment adj = new StockAdjustment();
                adj.setBranchId(branchId);
                adj.setAdjustmentNo(adjNo);
                adj.setMedicineId(batch.getMedicineId());
                adj.setBatchId(batchId);
                adj.setExpectedQty(expected);
                adj.setCountedQty(countedQty);
                adj.setDifferenceQty(diff);
                adj.setReasonCode(reasonCode);
                adj.setReasonDetails(reasonDetails);
                adj.setStatus("PENDING");
                adj.setRequestedBy(requester.getUserId());

                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO stock_adjustments (
                            branch_id, adjustment_no, medicine_id, batch_id, expected_qty,
                            counted_qty, difference_qty, reason_code, reason_details, status, requested_by
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?)
                        RETURNING adjustment_id, requested_at
                        """)) {
                    ps.setInt(1, branchId);
                    ps.setString(2, adjNo);
                    ps.setInt(3, batch.getMedicineId());
                    ps.setInt(4, batchId);
                    ps.setInt(5, expected);
                    ps.setInt(6, countedQty);
                    ps.setInt(7, diff);
                    ps.setString(8, reasonCode);
                    ps.setString(9, reasonDetails);
                    ps.setInt(10, requester.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            adj.setAdjustmentId(rs.getInt("adjustment_id"));
                            adj.setRequestedAt(rs.getObject("requested_at", OffsetDateTime.class));
                        }
                    }
                }
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, requester.getUserId(), requester.getUsername(),
                            AuditAction.STOCK_ADJUSTMENT_REQUESTED.name(), "STOCK_ADJUSTMENT", adjNo,
                            AuditOutcome.SUCCESS, "batchId=" + batchId + ",diff=" + diff);
                }
                conn.commit();
                return adj;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to request stock adjustment.", e);
        }
    }

    public StockAdjustment decideStockAdjustment(
            int branchId, int adjustmentId, User approver, boolean approve, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                StockAdjustment adj;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM stock_adjustments WHERE branch_id = ? AND adjustment_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, adjustmentId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Stock adjustment not found.");
                        adj = mapAdjustment(rs);
                    }
                }
                if (!"PENDING".equals(adj.getStatus())) {
                    throw new ValidationException("Only PENDING stock adjustments can be decided (current: " + adj.getStatus() + ").");
                }
                if (adj.getRequestedBy() == approver.getUserId()) {
                    throw new ValidationException("Maker-checker violation: requester cannot approve or reject their own stock adjustment.");
                }
                String newStatus = approve ? "APPROVED" : "REJECTED";
                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE stock_adjustments
                        SET status = ?, approved_by = ?, decided_at = CURRENT_TIMESTAMP
                        WHERE adjustment_id = ?
                        RETURNING decided_at
                        """)) {
                    ps.setString(1, newStatus);
                    ps.setInt(2, approver.getUserId());
                    ps.setInt(3, adjustmentId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) adj.setDecidedAt(rs.getObject("decided_at", OffsetDateTime.class));
                    }
                }
                adj.setStatus(newStatus);
                adj.setApprovedBy(approver.getUserId());
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, approver.getUserId(), approver.getUsername(),
                            approve ? AuditAction.STOCK_ADJUSTMENT_APPROVED.name() : AuditAction.STOCK_ADJUSTMENT_REJECTED.name(),
                            "STOCK_ADJUSTMENT", adj.getAdjustmentNo(),
                            AuditOutcome.SUCCESS, "adjId=" + adjustmentId);
                }
                conn.commit();
                return adj;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to decide stock adjustment.", e);
        }
    }

    public StockAdjustment executeStockAdjustment(
            int branchId, int adjustmentId, User executor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                StockAdjustment adj;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM stock_adjustments WHERE branch_id = ? AND adjustment_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, adjustmentId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Stock adjustment not found.");
                        adj = mapAdjustment(rs);
                    }
                }
                if (!"APPROVED".equals(adj.getStatus())) {
                    throw new ValidationException("Only APPROVED stock adjustments can be executed (current: " + adj.getStatus() + ").");
                }

                MedicineBatch batch;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM medicine_batches WHERE branch_id = ? AND batch_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, adj.getBatchId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Batch not found.");
                        batch = PharmacyCatalogRepository.mapBatch(rs);
                    }
                }

                int newQty = adj.getCountedQty();
                int actualDiff = newQty - batch.getAvailableQty();
                String newBatchStatus = newQty == 0 && batch.getStatus() == BatchStatus.AVAILABLE
                        ? BatchStatus.DEPLETED.name() : batch.getStatus().name();

                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE medicine_batches SET available_qty = ?, received_qty = GREATEST(received_qty, ?), status = ?, updated_at = CURRENT_TIMESTAMP WHERE batch_id = ?")) {
                    ps.setInt(1, newQty);
                    ps.setInt(2, newQty);
                    ps.setString(3, newBatchStatus);
                    ps.setInt(4, batch.getBatchId());
                    ps.executeUpdate();
                }

                if (actualDiff != 0) {
                    ProcurementRepository.insertMovement(conn, branchId, adj.getMedicineId(), adj.getBatchId(),
                            StockMovementType.STOCK_ADJUSTMENT, actualDiff > 0 ? "IN" : "OUT", Math.abs(actualDiff),
                            "STOCK_ADJUSTMENT", adj.getAdjustmentNo(), adj.getReasonCode() + ": " + adj.getReasonDetails(),
                            executor.getUserId());
                }
                PharmacyCatalogRepository.syncMedicineStockQty(conn, adj.getMedicineId());

                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE stock_adjustments
                        SET status = 'EXECUTED', executed_by = ?, executed_at = CURRENT_TIMESTAMP
                        WHERE adjustment_id = ?
                        RETURNING executed_at
                        """)) {
                    ps.setInt(1, executor.getUserId());
                    ps.setInt(2, adjustmentId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) adj.setExecutedAt(rs.getObject("executed_at", OffsetDateTime.class));
                    }
                }
                adj.setStatus("EXECUTED");
                adj.setExecutedBy(executor.getUserId());
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, executor.getUserId(), executor.getUsername(),
                            AuditAction.STOCK_ADJUSTMENT_EXECUTED.name(), "STOCK_ADJUSTMENT", adj.getAdjustmentNo(),
                            AuditOutcome.SUCCESS, "batchId=" + adj.getBatchId() + ",newQty=" + newQty);
                }
                conn.commit();
                return adj;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to execute stock adjustment.", e);
        }
    }

    public void updateBatchStatus(int branchId, int batchId, BatchStatus newStatus, String reason, User actor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                MedicineBatch batch;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM medicine_batches WHERE branch_id = ? AND batch_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, batchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Batch not found.");
                        batch = PharmacyCatalogRepository.mapBatch(rs);
                    }
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE medicine_batches SET status = ?, quarantine_reason = ?, updated_at = CURRENT_TIMESTAMP WHERE batch_id = ?")) {
                    ps.setString(1, newStatus.name());
                    ps.setString(2, reason);
                    ps.setInt(3, batchId);
                    ps.executeUpdate();
                }
                if (batch.getAvailableQty() > 0 && (newStatus == BatchStatus.QUARANTINED || newStatus == BatchStatus.RECALLED)) {
                    ProcurementRepository.insertMovement(conn, branchId, batch.getMedicineId(), batchId,
                            newStatus == BatchStatus.RECALLED ? StockMovementType.RECALL : StockMovementType.QUARANTINE,
                            "OUT", batch.getAvailableQty(), "BATCH_STATUS", String.valueOf(batchId), reason, actor.getUserId());
                }
                PharmacyCatalogRepository.syncMedicineStockQty(conn, batch.getMedicineId());
                if (auditRepo != null) {
                    AuditAction act = newStatus == BatchStatus.RECALLED
                            ? AuditAction.BATCH_RECALLED : AuditAction.BATCH_QUARANTINED;
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            act.name(), "MEDICINE_BATCH", String.valueOf(batchId),
                            AuditOutcome.SUCCESS, "status=" + newStatus + ",reason=" + reason);
                }
                conn.commit();
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to update batch status.", e);
        }
    }

    public void recordExpiredDisposal(int branchId, int batchId, String reason, User actor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                MedicineBatch batch;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM medicine_batches WHERE branch_id = ? AND batch_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, batchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Batch not found.");
                        batch = PharmacyCatalogRepository.mapBatch(rs);
                    }
                }
                boolean isExpired = batch.getStatus() == BatchStatus.EXPIRED
                        || (batch.getExpiryDate() != null && !batch.getExpiryDate().isAfter(LocalDate.now()));
                if (!isExpired) {
                    throw new ValidationException("Only expired batches can be disposed via expiry write-off.");
                }
                int qty = batch.getAvailableQty();
                if (qty <= 0) throw new ValidationException("Batch has zero remaining quantity to dispose.");

                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE medicine_batches SET available_qty = 0, status = 'EXPIRED', quarantine_reason = ?, updated_at = CURRENT_TIMESTAMP WHERE batch_id = ?")) {
                    ps.setString(1, "Disposed: " + reason);
                    ps.setInt(2, batchId);
                    ps.executeUpdate();
                }
                ProcurementRepository.insertMovement(conn, branchId, batch.getMedicineId(), batchId,
                        StockMovementType.EXPIRY, "OUT", qty,
                        "EXPIRY_DISPOSAL", "EXP-" + batchId, reason, actor.getUserId());
                PharmacyCatalogRepository.syncMedicineStockQty(conn, batch.getMedicineId());
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.EXPIRY_WRITEOFF_RECORDED.name(), "MEDICINE_BATCH", String.valueOf(batchId),
                            AuditOutcome.SUCCESS, "qty=" + qty + ",reason=" + reason);
                }
                conn.commit();
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to record expired stock disposal.", e);
        }
    }

    public List<StockAdjustment> findStockAdjustments(int branchId, boolean onlyPending) {
        String sql = onlyPending
                ? "SELECT * FROM stock_adjustments WHERE branch_id = ? AND status = 'PENDING' ORDER BY requested_at ASC"
                : "SELECT * FROM stock_adjustments WHERE branch_id = ? ORDER BY requested_at DESC LIMIT 50";
        List<StockAdjustment> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapAdjustment(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load stock adjustments.", e);
        }
    }

    public PharmacyAlertReport generateAlertReport(int branchId) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            int d1 = 7, d2 = 30, d3 = 60, d4 = 90;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT threshold_days_1, threshold_days_2, threshold_days_3, threshold_days_4 FROM pharmacy_alert_config WHERE branch_id = ?")) {
                ps.setInt(1, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        d1 = rs.getInt(1);
                        d2 = rs.getInt(2);
                        d3 = rs.getInt(3);
                        d4 = rs.getInt(4);
                    }
                }
            }
            List<Medicine> out = queryMeds(conn, "SELECT * FROM medicines WHERE branch_id = ? AND is_active = TRUE AND stock_qty = 0 ORDER BY name", branchId);
            List<Medicine> low = queryMeds(conn, "SELECT * FROM medicines WHERE branch_id = ? AND is_active = TRUE AND stock_qty > 0 AND stock_qty <= reorder_level ORDER BY name", branchId);
            List<MedicineBatch> expired = queryBatches(conn, "SELECT * FROM medicine_batches WHERE branch_id = ? AND available_qty > 0 AND (status = 'EXPIRED' OR expiry_date <= CURRENT_DATE) ORDER BY expiry_date ASC", branchId);
            List<MedicineBatch> exp7 = queryBatchesDays(conn, branchId, d1);
            List<MedicineBatch> exp30 = queryBatchesDays(conn, branchId, d2);
            List<MedicineBatch> exp60 = queryBatchesDays(conn, branchId, d3);
            List<MedicineBatch> exp90 = queryBatchesDays(conn, branchId, d4);
            List<MedicineBatch> quar = queryBatches(conn, "SELECT * FROM medicine_batches WHERE branch_id = ? AND status IN ('QUARANTINED', 'RECALLED') AND available_qty > 0 ORDER BY batch_id", branchId);
            List<Medicine> slow = queryMeds(conn, """
                    SELECT m.* FROM medicines m
                    WHERE m.branch_id = ? AND m.is_active = TRUE AND m.stock_qty > 0
                      AND NOT EXISTS (
                        SELECT 1 FROM stock_movements sm
                        WHERE sm.medicine_id = m.medicine_id
                          AND sm.movement_type = 'PHARMACY_SALE'
                          AND sm.created_at >= CURRENT_TIMESTAMP - INTERVAL '90 days'
                      )
                    ORDER BY m.name
                    """, branchId);
            return new PharmacyAlertReport(out, low, expired, exp7, exp30, exp60, exp90, quar, slow);
        } catch (SQLException e) {
            throw new DatabaseException("Failed to generate pharmacy alerts.", e);
        }
    }

    public PharmacyFinancialReport generateFinancialReport(int branchId) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            BigDecimal costVal = BigDecimal.ZERO;
            boolean costInc = false;
            BigDecimal retailVal = BigDecimal.ZERO;
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT COALESCE(SUM(available_qty * COALESCE(purchase_unit_cost, 0)), 0.00) AS cost_val,
                           BOOL_OR(purchase_unit_cost IS NULL AND available_qty > 0) AS cost_inc,
                           COALESCE(SUM(available_qty * selling_unit_price), 0.00) AS retail_val
                    FROM medicine_batches
                    WHERE branch_id = ? AND status = 'AVAILABLE' AND available_qty > 0
                    """)) {
                ps.setInt(1, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        costVal = rs.getBigDecimal("cost_val");
                        costInc = rs.getBoolean("cost_inc");
                        retailVal = rs.getBigDecimal("retail_val");
                    }
                }
            }

            BigDecimal totalPurchases = BigDecimal.ZERO;
            BigDecimal supplierOut = BigDecimal.ZERO;
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT COALESCE(SUM(total_amount), 0.00),
                           COALESCE(SUM(GREATEST(total_amount - paid_amount - credit_amount, 0)), 0.00)
                    FROM supplier_invoices WHERE branch_id = ?
                    """)) {
                ps.setInt(1, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        totalPurchases = rs.getBigDecimal(1);
                        supplierOut = rs.getBigDecimal(2);
                    }
                }
            }

            BigDecimal salesRev = BigDecimal.ZERO;
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT COALESCE(SUM(ii.line_total), 0.00)
                    FROM invoice_items ii
                    JOIN invoices i ON ii.invoice_id = i.invoice_id
                    WHERE i.branch_id = ? AND ii.item_type = 'PHARMACY'
                      AND i.status NOT IN ('CANCELLED', 'DRAFT')
                    """)) {
                ps.setInt(1, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) salesRev = rs.getBigDecimal(1);
                }
            }

            BigDecimal knownCogs = BigDecimal.ZERO;
            boolean marginInc = false;
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT COALESCE(SUM(iba.quantity * COALESCE(iba.unit_cost, 0)), 0.00) AS cogs,
                           BOOL_OR(iba.unit_cost IS NULL) AS inc
                    FROM invoice_batch_allocations iba
                    JOIN invoices i ON iba.invoice_id = i.invoice_id
                    WHERE i.branch_id = ? AND i.status NOT IN ('CANCELLED', 'DRAFT')
                    """)) {
                ps.setInt(1, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        knownCogs = rs.getBigDecimal("cogs");
                        marginInc = rs.getBoolean("inc");
                    }
                }
            }
            // If there were legacy pharmacy sales before invoice_batch_allocations existed, margin is incomplete
            if (salesRev.signum() > 0 && knownCogs.signum() == 0) marginInc = true;

            BigDecimal grossMargin = salesRev.subtract(knownCogs);
            return new PharmacyFinancialReport(
                    costVal, costInc, retailVal, totalPurchases, supplierOut,
                    salesRev, BigDecimal.ZERO, BigDecimal.ZERO, knownCogs, grossMargin, marginInc);
        } catch (SQLException e) {
            throw new DatabaseException("Failed to generate pharmacy financial report.", e);
        }
    }

    private MedicineReturn insertReturnRecord(
            Connection conn, int branchId, String retNo, String retType, Integer invoiceId,
            int batchId, int medicineId, Integer supplierId, int qty, String reason,
            String inspectionOutcome, boolean restocked, Integer approvalRequestId, int processedBy) throws SQLException {
        MedicineReturn mr = new MedicineReturn();
        mr.setBranchId(branchId);
        mr.setReturnNo(retNo);
        mr.setReturnType(retType);
        mr.setInvoiceId(invoiceId);
        mr.setBatchId(batchId);
        mr.setMedicineId(medicineId);
        mr.setSupplierId(supplierId);
        mr.setQuantity(qty);
        mr.setReason(reason);
        mr.setInspectionOutcome(inspectionOutcome);
        mr.setRestocked(restocked);
        mr.setApprovalRequestId(approvalRequestId);
        mr.setProcessedBy(processedBy);

        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO medicine_returns (
                    branch_id, return_no, return_type, invoice_id, batch_id, medicine_id,
                    supplier_id, quantity, reason, inspection_outcome, restocked,
                    approval_request_id, processed_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING return_id, created_at
                """)) {
            ps.setInt(1, branchId);
            ps.setString(2, retNo);
            ps.setString(3, retType);
            if (invoiceId == null) ps.setNull(4, Types.INTEGER); else ps.setInt(4, invoiceId);
            ps.setInt(5, batchId);
            ps.setInt(6, medicineId);
            if (supplierId == null) ps.setNull(7, Types.INTEGER); else ps.setInt(7, supplierId);
            ps.setInt(8, qty);
            ps.setString(9, reason);
            ps.setString(10, inspectionOutcome);
            ps.setBoolean(11, restocked);
            if (approvalRequestId == null) ps.setNull(12, Types.INTEGER); else ps.setInt(12, approvalRequestId);
            ps.setInt(13, processedBy);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    mr.setReturnId(rs.getInt("return_id"));
                    mr.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                }
            }
        }
        return mr;
    }

    private List<Medicine> queryMeds(Connection conn, String sql, int branchId) throws SQLException {
        List<Medicine> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(PharmacyCatalogRepository.mapMedicine(rs));
            }
        }
        return list;
    }

    private List<MedicineBatch> queryBatches(Connection conn, String sql, int branchId) throws SQLException {
        List<MedicineBatch> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(PharmacyCatalogRepository.mapBatch(rs));
            }
        }
        return list;
    }

    private List<MedicineBatch> queryBatchesDays(Connection conn, int branchId, int days) throws SQLException {
        String sql = """
                SELECT * FROM medicine_batches
                WHERE branch_id = ? AND status = 'AVAILABLE' AND available_qty > 0
                  AND expiry_date > CURRENT_DATE AND expiry_date <= ?
                ORDER BY expiry_date ASC
                """;
        List<MedicineBatch> list = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setDate(2, Date.valueOf(LocalDate.now().plusDays(days)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(PharmacyCatalogRepository.mapBatch(rs));
            }
        }
        return list;
    }

    private StockMovement mapMovement(ResultSet rs) throws SQLException {
        StockMovement m = new StockMovement();
        m.setMovementId(rs.getLong("movement_id"));
        m.setBranchId(rs.getInt("branch_id"));
        m.setMedicineId(rs.getInt("medicine_id"));
        m.setBatchId(rs.getInt("batch_id"));
        m.setMovementType(StockMovementType.valueOf(rs.getString("movement_type")));
        m.setDirection(rs.getString("direction"));
        m.setQuantity(rs.getInt("quantity"));
        m.setReferenceType(rs.getString("reference_type"));
        m.setReferenceId(rs.getString("reference_id"));
        m.setReason(rs.getString("reason"));
        m.setPerformedBy(rs.getObject("performed_by", Integer.class));
        m.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        return m;
    }

    private StockAdjustment mapAdjustment(ResultSet rs) throws SQLException {
        StockAdjustment a = new StockAdjustment();
        a.setAdjustmentId(rs.getInt("adjustment_id"));
        a.setBranchId(rs.getInt("branch_id"));
        a.setAdjustmentNo(rs.getString("adjustment_no"));
        a.setMedicineId(rs.getInt("medicine_id"));
        a.setBatchId(rs.getInt("batch_id"));
        a.setExpectedQty(rs.getInt("expected_qty"));
        a.setCountedQty(rs.getInt("counted_qty"));
        a.setDifferenceQty(rs.getInt("difference_qty"));
        a.setReasonCode(rs.getString("reason_code"));
        a.setReasonDetails(rs.getString("reason_details"));
        a.setStatus(rs.getString("status"));
        a.setRequestedBy(rs.getInt("requested_by"));
        a.setApprovedBy(rs.getObject("approved_by", Integer.class));
        a.setExecutedBy(rs.getObject("executed_by", Integer.class));
        a.setRequestedAt(rs.getObject("requested_at", OffsetDateTime.class));
        a.setDecidedAt(rs.getObject("decided_at", OffsetDateTime.class));
        a.setExecutedAt(rs.getObject("executed_at", OffsetDateTime.class));
        return a;
    }
}
