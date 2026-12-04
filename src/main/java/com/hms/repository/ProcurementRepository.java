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
import java.util.Optional;
import java.util.UUID;

public class ProcurementRepository {

    public PurchaseOrder createPurchaseOrder(PurchaseOrder po, User actor, AuditRepository auditRepo) {
        String poNo = "PO-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        BigDecimal total = BigDecimal.ZERO;
        for (PurchaseOrderItem item : po.getItems()) {
            BigDecimal line = item.getAgreedUnitCost().multiply(BigDecimal.valueOf(item.getOrderedQty()));
            item.setLineTotal(line);
            total = total.add(line);
        }
        po.setPoNumber(poNo);
        po.setTotalAmount(total);

        String insertPoSql = """
                INSERT INTO purchase_orders (
                    branch_id, po_number, supplier_id, expected_delivery_date,
                    status, total_amount, notes, created_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING po_id, created_at, updated_at
                """;
        String insertItemSql = """
                INSERT INTO purchase_order_items (
                    po_id, medicine_id, ordered_qty, received_qty, agreed_unit_cost, line_total
                ) VALUES (?, ?, ?, 0, ?, ?)
                RETURNING po_item_id
                """;

        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(insertPoSql)) {
                    ps.setInt(1, po.getBranchId());
                    ps.setString(2, poNo);
                    ps.setInt(3, po.getSupplierId());
                    if (po.getExpectedDeliveryDate() == null) ps.setNull(4, Types.DATE);
                    else ps.setDate(4, Date.valueOf(po.getExpectedDeliveryDate()));
                    ps.setString(5, po.getStatus().name());
                    ps.setBigDecimal(6, total);
                    if (po.getNotes() == null || po.getNotes().isBlank()) ps.setNull(7, Types.VARCHAR);
                    else ps.setString(7, po.getNotes().trim());
                    if (actor == null) ps.setNull(8, Types.INTEGER);
                    else ps.setInt(8, actor.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            po.setPoId(rs.getInt("po_id"));
                            po.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                            po.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }
                for (PurchaseOrderItem item : po.getItems()) {
                    item.setPoId(po.getPoId());
                    try (PreparedStatement ps = conn.prepareStatement(insertItemSql)) {
                        ps.setInt(1, po.getPoId());
                        ps.setInt(2, item.getMedicineId());
                        ps.setInt(3, item.getOrderedQty());
                        ps.setBigDecimal(4, item.getAgreedUnitCost());
                        ps.setBigDecimal(5, item.getLineTotal());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) item.setPoItemId(rs.getInt("po_item_id"));
                        }
                    }
                }
                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, po.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.PO_CREATED.name(), "PURCHASE_ORDER", poNo,
                            AuditOutcome.SUCCESS, "supplierId=" + po.getSupplierId() + ",total=" + total);
                }
                conn.commit();
                return po;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to create purchase order.", e);
        }
    }

    public PurchaseOrder approvePurchaseOrder(int branchId, int poId, User approver, AuditRepository auditRepo) {
        String lockSql = "SELECT * FROM purchase_orders WHERE branch_id = ? AND po_id = ? FOR UPDATE";
        String updateSql = """
                UPDATE purchase_orders
                SET status = 'APPROVED', approved_by = ?, approved_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                WHERE po_id = ? AND branch_id = ?
                RETURNING approved_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                PurchaseOrder po;
                try (PreparedStatement ps = conn.prepareStatement(lockSql)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, poId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Purchase order not found.");
                        po = mapPo(rs);
                    }
                }
                if (po.getStatus() != PurchaseOrderStatus.DRAFT && po.getStatus() != PurchaseOrderStatus.SUBMITTED) {
                    throw new ValidationException("Only DRAFT or SUBMITTED purchase orders can be approved (current: " + po.getStatus() + ").");
                }
                try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                    ps.setInt(1, approver.getUserId());
                    ps.setInt(2, poId);
                    ps.setInt(3, branchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) po.setApprovedAt(rs.getObject("approved_at", OffsetDateTime.class));
                    }
                }
                po.setStatus(PurchaseOrderStatus.APPROVED);
                po.setApprovedBy(approver.getUserId());
                if (auditRepo != null) {
                    auditRepo.insert(conn, branchId, approver.getUserId(), approver.getUsername(),
                            AuditAction.PO_APPROVED.name(), "PURCHASE_ORDER", po.getPoNumber(),
                            AuditOutcome.SUCCESS, "poId=" + poId);
                }
                conn.commit();
                return po;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to approve purchase order.", e);
        }
    }

    public GoodsReceipt receiveGoods(GoodsReceipt grn, boolean allowOverReceipt, User actor, AuditRepository auditRepo) {
        String grnNo = "GRN-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        grn.setGrnNumber(grnNo);

        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int nearExpiryDays = getNearExpiryDays(conn, grn.getBranchId());
                LocalDate today = LocalDate.now();
                LocalDate nearExpiryCutoff = today.plusDays(nearExpiryDays);

                if (grn.getPoId() != null) {
                    try (PreparedStatement ps = conn.prepareStatement(
                            "SELECT status, supplier_id FROM purchase_orders WHERE branch_id = ? AND po_id = ? FOR UPDATE")) {
                        ps.setInt(1, grn.getBranchId());
                        ps.setInt(2, grn.getPoId());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) throw new ResourceNotFoundException("Purchase order not found.");
                            PurchaseOrderStatus st = PurchaseOrderStatus.valueOf(rs.getString("status"));
                            if (st != PurchaseOrderStatus.APPROVED && st != PurchaseOrderStatus.PARTIALLY_RECEIVED) {
                                throw new ValidationException("Purchase order must be APPROVED or PARTIALLY_RECEIVED to receive goods.");
                            }
                            if (rs.getInt("supplier_id") != grn.getSupplierId()) {
                                throw new ValidationException("Goods receipt supplier does not match Purchase Order supplier.");
                            }
                        }
                    }
                }

                BigDecimal totalAcceptedCost = BigDecimal.ZERO;
                for (GoodsReceiptItem item : grn.getItems()) {
                    if (item.getExpiryDate() == null || !item.getExpiryDate().isAfter(today)) {
                        throw new ValidationException("Cannot accept already-expired stock (batch "
                                + item.getManufacturerBatchNo() + ", expiry " + item.getExpiryDate() + ").");
                    }
                    item.setNearExpiryFlagged(!item.getExpiryDate().isAfter(nearExpiryCutoff));
                    totalAcceptedCost = totalAcceptedCost.add(
                            item.getUnitCost().multiply(BigDecimal.valueOf(item.getAcceptedQty())));
                }
                grn.setTotalAmount(totalAcceptedCost);

                String insertGrnSql = """
                        INSERT INTO goods_receipts (
                            branch_id, grn_number, po_id, supplier_id, supplier_invoice_no,
                            total_amount, received_by, notes
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        RETURNING grn_id, received_at
                        """;
                try (PreparedStatement ps = conn.prepareStatement(insertGrnSql)) {
                    ps.setInt(1, grn.getBranchId());
                    ps.setString(2, grnNo);
                    if (grn.getPoId() == null) ps.setNull(3, Types.INTEGER);
                    else ps.setInt(3, grn.getPoId());
                    ps.setInt(4, grn.getSupplierId());
                    ps.setString(5, grn.getSupplierInvoiceNo().trim());
                    ps.setBigDecimal(6, totalAcceptedCost);
                    ps.setInt(7, actor.getUserId());
                    if (grn.getNotes() == null || grn.getNotes().isBlank()) ps.setNull(8, Types.VARCHAR);
                    else ps.setString(8, grn.getNotes().trim());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            grn.setGrnId(rs.getInt("grn_id"));
                            grn.setReceivedAt(rs.getObject("received_at", OffsetDateTime.class));
                        }
                    }
                }

                for (GoodsReceiptItem item : grn.getItems()) {
                    if (item.getPoItemId() != null) {
                        try (PreparedStatement ps = conn.prepareStatement(
                                "SELECT ordered_qty, received_qty FROM purchase_order_items WHERE po_item_id = ? AND po_id = ? FOR UPDATE")) {
                            ps.setInt(1, item.getPoItemId());
                            ps.setInt(2, grn.getPoId());
                            try (ResultSet rs = ps.executeQuery()) {
                                if (!rs.next()) throw new ResourceNotFoundException("PO item not found.");
                                int ordered = rs.getInt("ordered_qty");
                                int prevRec = rs.getInt("received_qty");
                                if (!allowOverReceipt && prevRec + item.getReceivedQty() > ordered) {
                                    throw new ValidationException("Received quantity exceeds PO ordered quantity for medicine ID "
                                            + item.getMedicineId() + " (ordered=" + ordered + ", alreadyReceived=" + prevRec + ").");
                                }
                            }
                        }
                        try (PreparedStatement ps = conn.prepareStatement(
                                "UPDATE purchase_order_items SET received_qty = received_qty + ? WHERE po_item_id = ?")) {
                            ps.setInt(1, item.getReceivedQty());
                            ps.setInt(2, item.getPoItemId());
                            ps.executeUpdate();
                        }
                    }

                    BigDecimal sellingPrice = item.getSellingUnitPrice();
                    if (sellingPrice == null) {
                        try (PreparedStatement ps = conn.prepareStatement(
                                "SELECT unit_price FROM medicines WHERE medicine_id = ?")) {
                            ps.setInt(1, item.getMedicineId());
                            try (ResultSet rs = ps.executeQuery()) {
                                if (!rs.next()) throw new ResourceNotFoundException("Medicine not found: " + item.getMedicineId());
                                sellingPrice = rs.getBigDecimal("unit_price");
                            }
                        }
                    }

                    Integer primaryBatchId = null;
                    if (item.getAcceptedQty() > 0) {
                        primaryBatchId = insertBatch(conn, grn, item, sellingPrice, item.getAcceptedQty(), "AVAILABLE", null);
                        item.setBatchId(primaryBatchId);
                        insertMovement(conn, grn.getBranchId(), item.getMedicineId(), primaryBatchId,
                                StockMovementType.PURCHASE_RECEIPT, "IN", item.getAcceptedQty(),
                                "GOODS_RECEIPT", grnNo, "GRN accepted stock", actor.getUserId());
                        if (auditRepo != null) {
                            auditRepo.insert(conn, grn.getBranchId(), actor.getUserId(), actor.getUsername(),
                                    AuditAction.BATCH_REGISTERED.name(), "MEDICINE_BATCH", String.valueOf(primaryBatchId),
                                    AuditOutcome.SUCCESS, "medId=" + item.getMedicineId() + ",qty=" + item.getAcceptedQty());
                        }
                    }
                    if (item.getRejectedQty() > 0) {
                        int rejBatchId = insertBatch(conn, grn, item, sellingPrice, item.getRejectedQty(),
                                "QUARANTINED", "Rejected during GRN " + grnNo);
                        if (primaryBatchId == null) item.setBatchId(rejBatchId);
                        insertMovement(conn, grn.getBranchId(), item.getMedicineId(), rejBatchId,
                                StockMovementType.QUARANTINE, "IN", item.getRejectedQty(),
                                "GOODS_RECEIPT_REJECT", grnNo, "Rejected at goods receipt", actor.getUserId());
                    }

                    try (PreparedStatement ps = conn.prepareStatement("""
                            INSERT INTO goods_receipt_items (
                                grn_id, po_item_id, medicine_id, batch_id, manufacturer_batch_no,
                                expiry_date, received_qty, accepted_qty, rejected_qty, unit_cost, near_expiry_flagged
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            RETURNING grn_item_id
                            """)) {
                        ps.setInt(1, grn.getGrnId());
                        if (item.getPoItemId() == null) ps.setNull(2, Types.INTEGER);
                        else ps.setInt(2, item.getPoItemId());
                        ps.setInt(3, item.getMedicineId());
                        if (item.getBatchId() == null) ps.setNull(4, Types.INTEGER);
                        else ps.setInt(4, item.getBatchId());
                        ps.setString(5, item.getManufacturerBatchNo().trim());
                        ps.setDate(6, Date.valueOf(item.getExpiryDate()));
                        ps.setInt(7, item.getReceivedQty());
                        ps.setInt(8, item.getAcceptedQty());
                        ps.setInt(9, item.getRejectedQty());
                        ps.setBigDecimal(10, item.getUnitCost());
                        ps.setBoolean(11, item.isNearExpiryFlagged());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) item.setGrnItemId(rs.getInt("grn_item_id"));
                        }
                    }
                    PharmacyCatalogRepository.syncMedicineStockQty(conn, item.getMedicineId());
                }

                if (grn.getPoId() != null) {
                    updatePoStatusAfterReceipt(conn, grn.getPoId());
                }

                // Create supplier payable invoice
                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO supplier_invoices (
                            branch_id, grn_id, supplier_id, invoice_no, total_amount, paid_amount, status
                        ) VALUES (?, ?, ?, ?, ?, 0.00, ?)
                        """)) {
                    ps.setInt(1, grn.getBranchId());
                    ps.setInt(2, grn.getGrnId());
                    ps.setInt(3, grn.getSupplierId());
                    ps.setString(4, grn.getSupplierInvoiceNo().trim());
                    ps.setBigDecimal(5, totalAcceptedCost);
                    ps.setString(6, totalAcceptedCost.signum() == 0 ? "PAID" : "UNPAID");
                    ps.executeUpdate();
                }

                if (auditRepo != null) {
                    auditRepo.insert(conn, grn.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.GOODS_RECEIVED.name(), "GOODS_RECEIPT", grnNo,
                            AuditOutcome.SUCCESS, "supplierId=" + grn.getSupplierId() + ",total=" + totalAcceptedCost);
                }
                conn.commit();
                return grn;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                if (e instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                    throw new ValidationException("Duplicate supplier invoice number for this supplier.");
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to process goods receipt.", e);
        }
    }

    public SupplierPayment recordSupplierPayment(
            int branchId, int supplierInvoiceId, BigDecimal amount, String paymentMode,
            String referenceNo, User actor, AuditRepository auditRepo) {
        String lockSql = "SELECT * FROM supplier_invoices WHERE branch_id = ? AND supplier_invoice_id = ? FOR UPDATE";
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                SupplierInvoice inv;
                try (PreparedStatement ps = conn.prepareStatement(lockSql)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, supplierInvoiceId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Supplier invoice not found.");
                        inv = mapSupplierInvoice(rs);
                    }
                }
                BigDecimal due = inv.getBalanceDue();
                if (amount.compareTo(due) > 0) {
                    throw new ValidationException("Payment amount INR " + amount + " exceeds outstanding balance INR " + due);
                }

                SupplierPayment sp = new SupplierPayment();
                sp.setBranchId(branchId);
                sp.setSupplierInvoiceId(supplierInvoiceId);
                sp.setSupplierId(inv.getSupplierId());
                sp.setAmount(amount);
                sp.setPaymentDate(LocalDate.now());
                sp.setPaymentMode(paymentMode);
                sp.setReferenceNo(referenceNo);
                sp.setPaidBy(actor.getUserId());

                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO supplier_payments (
                            branch_id, supplier_invoice_id, supplier_id, amount,
                            payment_date, payment_mode, reference_no, paid_by
                        ) VALUES (?, ?, ?, ?, CURRENT_DATE, ?, ?, ?)
                        RETURNING supplier_payment_id, created_at
                        """)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, supplierInvoiceId);
                    ps.setInt(3, inv.getSupplierId());
                    ps.setBigDecimal(4, amount);
                    ps.setString(5, paymentMode);
                    if (referenceNo == null || referenceNo.isBlank()) ps.setNull(6, Types.VARCHAR);
                    else ps.setString(6, referenceNo.trim());
                    ps.setInt(7, actor.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            sp.setSupplierPaymentId(rs.getInt("supplier_payment_id"));
                            sp.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                        }
                    }
                }

                BigDecimal newPaid = inv.getPaidAmount().add(amount);
                String newStatus = newPaid.add(inv.getCreditAmount()).compareTo(inv.getTotalAmount()) >= 0 ? "PAID" : "PARTIAL";
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE supplier_invoices SET paid_amount = ?, status = ? WHERE supplier_invoice_id = ?")) {
                    ps.setBigDecimal(1, newPaid);
                    ps.setString(2, newStatus);
                    ps.setInt(3, supplierInvoiceId);
                    ps.executeUpdate();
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
            throw new DatabaseException("Failed to record supplier payment.", e);
        }
    }

    public List<PurchaseOrder> findPurchaseOrders(int branchId, Integer supplierId) {
        String sql = supplierId == null
                ? "SELECT * FROM purchase_orders WHERE branch_id = ? ORDER BY created_at DESC LIMIT 50"
                : "SELECT * FROM purchase_orders WHERE branch_id = ? AND supplier_id = ? ORDER BY created_at DESC LIMIT 50";
        List<PurchaseOrder> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            if (supplierId != null) ps.setInt(2, supplierId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapPo(rs));
            }
            for (PurchaseOrder po : list) {
                po.setItems(findPoItems(conn, po.getPoId()));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load purchase orders.", e);
        }
    }

    public Optional<PurchaseOrder> findPurchaseOrderById(int branchId, int poId) {
        String sql = "SELECT * FROM purchase_orders WHERE branch_id = ? AND po_id = ?";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, poId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                PurchaseOrder po = mapPo(rs);
                po.setItems(findPoItems(conn, po.getPoId()));
                return Optional.of(po);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load purchase order.", e);
        }
    }

    public List<SupplierInvoice> findSupplierInvoices(int branchId, Integer supplierId, boolean onlyOutstanding) {
        StringBuilder sql = new StringBuilder("SELECT * FROM supplier_invoices WHERE branch_id = ?");
        if (supplierId != null) sql.append(" AND supplier_id = ?");
        if (onlyOutstanding) sql.append(" AND total_amount - paid_amount - credit_amount > 0");
        sql.append(" ORDER BY created_at DESC LIMIT 100");
        List<SupplierInvoice> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            ps.setInt(idx++, branchId);
            if (supplierId != null) ps.setInt(idx, supplierId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapSupplierInvoice(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load supplier invoices.", e);
        }
    }

    private int insertBatch(Connection conn, GoodsReceipt grn, GoodsReceiptItem item, BigDecimal sellingPrice,
                            int qty, String status, String quarantineReason) throws SQLException {
        String sql = """
                INSERT INTO medicine_batches (
                    branch_id, medicine_id, supplier_id, manufacturer_batch_no,
                    manufacturing_date, expiry_date, received_qty, available_qty,
                    purchase_unit_cost, selling_unit_price, mrp, received_date,
                    storage_location, status, is_legacy_incomplete, quarantine_reason
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_DATE, ?, ?, FALSE, ?)
                RETURNING batch_id
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, grn.getBranchId());
            ps.setInt(2, item.getMedicineId());
            ps.setInt(3, grn.getSupplierId());
            ps.setString(4, item.getManufacturerBatchNo().trim());
            if (item.getManufacturingDate() == null) ps.setNull(5, Types.DATE);
            else ps.setDate(5, Date.valueOf(item.getManufacturingDate()));
            ps.setDate(6, Date.valueOf(item.getExpiryDate()));
            ps.setInt(7, qty);
            ps.setInt(8, qty);
            ps.setBigDecimal(9, item.getUnitCost());
            ps.setBigDecimal(10, sellingPrice);
            if (item.getMrp() == null) ps.setNull(11, Types.NUMERIC);
            else ps.setBigDecimal(11, item.getMrp());
            if (item.getStorageLocation() == null || item.getStorageLocation().isBlank()) ps.setString(12, "MAIN-PHARMACY");
            else ps.setString(12, item.getStorageLocation().trim());
            ps.setString(13, status);
            if (quarantineReason == null) ps.setNull(14, Types.VARCHAR);
            else ps.setString(14, quarantineReason);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt("batch_id");
            }
        }
    }

    public static void insertMovement(Connection conn, int branchId, int medicineId, int batchId,
                                      StockMovementType type, String direction, int qty,
                                      String refType, String refId, String reason, Integer userId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO stock_movements (
                    branch_id, medicine_id, batch_id, movement_type, direction,
                    quantity, reference_type, reference_id, reason, performed_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            ps.setInt(1, branchId);
            ps.setInt(2, medicineId);
            ps.setInt(3, batchId);
            ps.setString(4, type.name());
            ps.setString(5, direction);
            ps.setInt(6, qty);
            ps.setString(7, refType);
            ps.setString(8, refId);
            if (reason == null || reason.isBlank()) ps.setNull(9, Types.VARCHAR);
            else ps.setString(9, reason.trim());
            if (userId == null) ps.setNull(10, Types.INTEGER);
            else ps.setInt(10, userId);
            ps.executeUpdate();
        }
    }

    private void updatePoStatusAfterReceipt(Connection conn, int poId) throws SQLException {
        String checkSql = "SELECT BOOL_AND(received_qty >= ordered_qty) AS all_rec FROM purchase_order_items WHERE po_id = ?";
        boolean allReceived = false;
        try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
            ps.setInt(1, poId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) allReceived = rs.getBoolean("all_rec");
            }
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE purchase_orders SET status = ?, updated_at = CURRENT_TIMESTAMP WHERE po_id = ?")) {
            ps.setString(1, allReceived ? PurchaseOrderStatus.RECEIVED.name() : PurchaseOrderStatus.PARTIALLY_RECEIVED.name());
            ps.setInt(2, poId);
            ps.executeUpdate();
        }
    }

    private int getNearExpiryDays(Connection conn, int branchId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT near_expiry_grn_days FROM pharmacy_alert_config WHERE branch_id = ?")) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        }
        return 90;
    }

    private List<PurchaseOrderItem> findPoItems(Connection conn, int poId) throws SQLException {
        List<PurchaseOrderItem> items = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM purchase_order_items WHERE po_id = ? ORDER BY po_item_id")) {
            ps.setInt(1, poId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PurchaseOrderItem it = new PurchaseOrderItem();
                    it.setPoItemId(rs.getInt("po_item_id"));
                    it.setPoId(rs.getInt("po_id"));
                    it.setMedicineId(rs.getInt("medicine_id"));
                    it.setOrderedQty(rs.getInt("ordered_qty"));
                    it.setReceivedQty(rs.getInt("received_qty"));
                    it.setAgreedUnitCost(rs.getBigDecimal("agreed_unit_cost"));
                    it.setLineTotal(rs.getBigDecimal("line_total"));
                    items.add(it);
                }
            }
        }
        return items;
    }

    private PurchaseOrder mapPo(ResultSet rs) throws SQLException {
        PurchaseOrder po = new PurchaseOrder();
        po.setPoId(rs.getInt("po_id"));
        po.setBranchId(rs.getInt("branch_id"));
        po.setPoNumber(rs.getString("po_number"));
        po.setSupplierId(rs.getInt("supplier_id"));
        Date exp = rs.getDate("expected_delivery_date");
        if (exp != null) po.setExpectedDeliveryDate(exp.toLocalDate());
        po.setStatus(PurchaseOrderStatus.valueOf(rs.getString("status")));
        po.setTotalAmount(rs.getBigDecimal("total_amount"));
        po.setNotes(rs.getString("notes"));
        po.setCreatedBy(rs.getObject("created_by", Integer.class));
        po.setApprovedBy(rs.getObject("approved_by", Integer.class));
        po.setApprovedAt(rs.getObject("approved_at", OffsetDateTime.class));
        po.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        po.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return po;
    }

    private SupplierInvoice mapSupplierInvoice(ResultSet rs) throws SQLException {
        SupplierInvoice si = new SupplierInvoice();
        si.setSupplierInvoiceId(rs.getInt("supplier_invoice_id"));
        si.setBranchId(rs.getInt("branch_id"));
        si.setGrnId(rs.getInt("grn_id"));
        si.setSupplierId(rs.getInt("supplier_id"));
        si.setInvoiceNo(rs.getString("invoice_no"));
        si.setTotalAmount(rs.getBigDecimal("total_amount"));
        si.setPaidAmount(rs.getBigDecimal("paid_amount"));
        si.setCreditAmount(rs.getBigDecimal("credit_amount"));
        si.setStatus(rs.getString("status"));
        si.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        return si;
    }
}
