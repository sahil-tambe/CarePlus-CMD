package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AuditRepository;
import com.hms.repository.PharmacyInventoryRepository;
import com.hms.security.Permission;
import com.hms.security.RolePermissionPolicy;

import java.util.List;

public class PharmacyInventoryService {

    private final PharmacyInventoryRepository inventoryRepository;
    private final AuthService authService;
    private final AuditRepository auditRepository;

    public PharmacyInventoryService(
            PharmacyInventoryRepository inventoryRepository,
            AuthService authService,
            AuditRepository auditRepository) {
        this.inventoryRepository = inventoryRepository;
        this.authService = authService;
        this.auditRepository = auditRepository;
    }

    public List<StockMovement> getStockMovements(Integer medicineId, int limit) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_PHARMACY_CATALOG);
        return inventoryRepository.findStockMovements(actor == null ? 1 : actor.getBranchId(), medicineId, limit);
    }

    public MedicineReturn processPatientReturn(
            int invoiceId, int batchId, int qty, String reason,
            String inspectionOutcome, boolean restockRequested, Integer approvalRequestId) {
        User actor = requirePermissionIfConfigured(Permission.PROCESS_MEDICINE_RETURN);
        if (qty <= 0) throw new ValidationException("Returned quantity must be positive.");
        if (reason == null || reason.isBlank()) throw new ValidationException("Return reason is required.");
        if (inspectionOutcome == null || inspectionOutcome.isBlank()) {
            throw new ValidationException("Inspection outcome is required.");
        }
        boolean restockAuthorized = actor != null && RolePermissionPolicy.hasPermission(actor.getRole(), Permission.APPROVE_STOCK_ADJUSTMENT);
        return inventoryRepository.processPatientReturn(
                actor == null ? 1 : actor.getBranchId(), invoiceId, batchId, qty,
                reason.trim(), inspectionOutcome.trim(), restockRequested, restockAuthorized,
                approvalRequestId, actor, auditRepository);
    }

    public MedicineReturn processSupplierReturn(int supplierId, int batchId, int qty, String reason) {
        User actor = requirePermissionIfConfigured(Permission.PROCESS_SUPPLIER_RETURN);
        if (supplierId <= 0) throw new ValidationException("Valid supplier is required.");
        if (qty <= 0) throw new ValidationException("Returned quantity must be positive.");
        if (reason == null || reason.isBlank()) throw new ValidationException("Return reason is required.");
        return inventoryRepository.processSupplierReturn(
                actor == null ? 1 : actor.getBranchId(), supplierId, batchId, qty, reason.trim(), actor, auditRepository);
    }

    public StockAdjustment requestStockAdjustment(int batchId, int countedQty, String reasonCode, String reasonDetails) {
        User actor = requirePermissionIfConfigured(Permission.REQUEST_STOCK_ADJUSTMENT);
        if (countedQty < 0) throw new ValidationException("Counted quantity cannot be negative.");
        if (reasonCode == null || reasonCode.isBlank()) throw new ValidationException("Reason code is required.");
        if (reasonDetails == null || reasonDetails.trim().length() < 3) {
            throw new ValidationException("Detailed adjustment reason is mandatory.");
        }
        return inventoryRepository.requestStockAdjustment(
                actor == null ? 1 : actor.getBranchId(), batchId, countedQty,
                reasonCode.trim().toUpperCase(), reasonDetails.trim(), actor, auditRepository);
    }

    public StockAdjustment approveStockAdjustment(int adjustmentId) {
        User approver = requirePermissionIfConfigured(Permission.APPROVE_STOCK_ADJUSTMENT);
        return inventoryRepository.decideStockAdjustment(
                approver == null ? 1 : approver.getBranchId(), adjustmentId, approver, true, auditRepository);
    }

    public StockAdjustment rejectStockAdjustment(int adjustmentId) {
        User approver = requirePermissionIfConfigured(Permission.APPROVE_STOCK_ADJUSTMENT);
        return inventoryRepository.decideStockAdjustment(
                approver == null ? 1 : approver.getBranchId(), adjustmentId, approver, false, auditRepository);
    }

    public StockAdjustment executeStockAdjustment(int adjustmentId) {
        User executor = requirePermissionIfConfigured(Permission.APPROVE_STOCK_ADJUSTMENT);
        return inventoryRepository.executeStockAdjustment(
                executor == null ? 1 : executor.getBranchId(), adjustmentId, executor, auditRepository);
    }

    public void quarantineBatch(int batchId, String reason) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_MEDICINE_CATALOG);
        if (reason == null || reason.isBlank()) throw new ValidationException("Quarantine reason is required.");
        inventoryRepository.updateBatchStatus(
                actor == null ? 1 : actor.getBranchId(), batchId, BatchStatus.QUARANTINED, reason.trim(), actor, auditRepository);
    }

    public void recallBatch(int batchId, String reason) {
        User actor = requirePermissionIfConfigured(Permission.APPROVE_STOCK_ADJUSTMENT);
        if (reason == null || reason.isBlank()) throw new ValidationException("Recall reason is required.");
        inventoryRepository.updateBatchStatus(
                actor == null ? 1 : actor.getBranchId(), batchId, BatchStatus.RECALLED, reason.trim(), actor, auditRepository);
    }

    public void recordExpiredDisposal(int batchId, String reason) {
        User actor = requirePermissionIfConfigured(Permission.APPROVE_STOCK_ADJUSTMENT);
        if (reason == null || reason.isBlank()) throw new ValidationException("Disposal reason is required.");
        inventoryRepository.recordExpiredDisposal(
                actor == null ? 1 : actor.getBranchId(), batchId, reason.trim(), actor, auditRepository);
    }

    public List<StockAdjustment> getStockAdjustments(boolean onlyPending) {
        User actor = requirePermissionIfConfigured(Permission.REQUEST_STOCK_ADJUSTMENT);
        return inventoryRepository.findStockAdjustments(actor == null ? 1 : actor.getBranchId(), onlyPending);
    }

    public PharmacyAlertReport getAlerts() {
        User actor = requirePermissionIfConfigured(Permission.VIEW_PHARMACY_CATALOG);
        return inventoryRepository.generateAlertReport(actor == null ? 1 : actor.getBranchId());
    }

    public PharmacyFinancialReport getFinancialReport() {
        User actor = requirePermissionIfConfigured(Permission.VIEW_PHARMACY_REPORTS);
        return inventoryRepository.generateFinancialReport(actor == null ? 1 : actor.getBranchId());
    }

    private User requirePermissionIfConfigured(Permission permission) {
        if (authService == null) return null;
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }
}
