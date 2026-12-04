package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AuditRepository;
import com.hms.repository.ProcurementRepository;
import com.hms.security.Permission;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public class ProcurementService {

    private final ProcurementRepository procurementRepository;
    private final AuthService authService;
    private final AuditRepository auditRepository;

    public ProcurementService(
            ProcurementRepository procurementRepository,
            AuthService authService,
            AuditRepository auditRepository) {
        this.procurementRepository = procurementRepository;
        this.authService = authService;
        this.auditRepository = auditRepository;
    }

    public PurchaseOrder createPurchaseOrder(PurchaseOrder po) {
        User actor = requirePermissionIfConfigured(Permission.CREATE_PURCHASE_ORDER);
        if (po == null || po.getSupplierId() <= 0) throw new ValidationException("Valid supplier is required.");
        if (po.getItems() == null || po.getItems().isEmpty()) {
            throw new ValidationException("Purchase order must contain at least one medicine item.");
        }
        for (PurchaseOrderItem item : po.getItems()) {
            if (item.getMedicineId() <= 0) throw new ValidationException("Valid medicine ID is required.");
            if (item.getOrderedQty() <= 0) throw new ValidationException("Ordered quantity must be positive.");
            if (item.getAgreedUnitCost() == null || item.getAgreedUnitCost().signum() < 0) {
                throw new ValidationException("Agreed unit cost cannot be negative.");
            }
            item.setAgreedUnitCost(BillingRules.money(item.getAgreedUnitCost()));
        }
        po.setBranchId(actor == null ? 1 : actor.getBranchId());
        if (po.getStatus() == null) po.setStatus(PurchaseOrderStatus.SUBMITTED);
        return procurementRepository.createPurchaseOrder(po, actor, auditRepository);
    }

    public PurchaseOrder approvePurchaseOrder(int poId) {
        User approver = requirePermissionIfConfigured(Permission.APPROVE_PURCHASE_ORDER);
        return procurementRepository.approvePurchaseOrder(approver == null ? 1 : approver.getBranchId(), poId, approver, auditRepository);
    }

    public GoodsReceipt receiveGoods(GoodsReceipt grn) {
        User actor = requirePermissionIfConfigured(Permission.RECEIVE_GOODS);
        if (grn == null || grn.getSupplierId() <= 0) throw new ValidationException("Valid supplier is required.");
        if (grn.getSupplierInvoiceNo() == null || grn.getSupplierInvoiceNo().isBlank()) {
            throw new ValidationException("Supplier invoice number is required.");
        }
        if (grn.getItems() == null || grn.getItems().isEmpty()) {
            throw new ValidationException("Goods receipt must include at least one item.");
        }
        LocalDate today = LocalDate.now();
        for (GoodsReceiptItem item : grn.getItems()) {
            if (item.getMedicineId() <= 0) throw new ValidationException("Valid medicine ID is required.");
            if (item.getManufacturerBatchNo() == null || item.getManufacturerBatchNo().isBlank()) {
                throw new ValidationException("Manufacturer batch number is required.");
            }
            if (item.getExpiryDate() == null || !item.getExpiryDate().isAfter(today)) {
                throw new ValidationException("Expiry date must be in the future; already-expired stock is rejected.");
            }
            if (item.getReceivedQty() <= 0) throw new ValidationException("Received quantity must be positive.");
            if (item.getAcceptedQty() < 0 || item.getRejectedQty() < 0
                    || item.getAcceptedQty() + item.getRejectedQty() != item.getReceivedQty()) {
                throw new ValidationException("Accepted + rejected quantity must equal received quantity.");
            }
            if (item.getUnitCost() == null || item.getUnitCost().signum() < 0) {
                throw new ValidationException("Purchase unit cost cannot be negative.");
            }
            item.setUnitCost(BillingRules.money(item.getUnitCost()));
        }
        grn.setBranchId(actor == null ? 1 : actor.getBranchId());
        grn.setReceivedBy(actor == null ? 1 : actor.getUserId());
        boolean allowOverReceipt = actor != null && authService != null
                && com.hms.security.RolePermissionPolicy.hasPermission(actor.getRole(), Permission.APPROVE_PURCHASE_ORDER);
        return procurementRepository.receiveGoods(grn, allowOverReceipt, actor, auditRepository);
    }

    public SupplierPayment recordSupplierPayment(int supplierInvoiceId, BigDecimal amount, String mode, String referenceNo) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_SUPPLIERS);
        if (amount == null || amount.signum() <= 0) throw new ValidationException("Payment amount must be positive.");
        if (mode == null || mode.isBlank()) throw new ValidationException("Payment mode is required.");
        return procurementRepository.recordSupplierPayment(
                actor == null ? 1 : actor.getBranchId(), supplierInvoiceId, BillingRules.money(amount),
                mode.trim().toUpperCase(), referenceNo, actor, auditRepository);
    }

    public List<PurchaseOrder> getPurchaseOrders(Integer supplierId) {
        User actor = requirePermissionIfConfigured(Permission.CREATE_PURCHASE_ORDER);
        return procurementRepository.findPurchaseOrders(actor == null ? 1 : actor.getBranchId(), supplierId);
    }

    public List<SupplierInvoice> getSupplierInvoices(Integer supplierId, boolean onlyOutstanding) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_SUPPLIERS);
        return procurementRepository.findSupplierInvoices(actor == null ? 1 : actor.getBranchId(), supplierId, onlyOutstanding);
    }

    private User requirePermissionIfConfigured(Permission permission) {
        if (authService == null) return null;
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }
}
