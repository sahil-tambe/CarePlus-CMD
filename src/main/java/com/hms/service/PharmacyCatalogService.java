package com.hms.service;

import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AuditRepository;
import com.hms.repository.PharmacyCatalogRepository;
import com.hms.security.Permission;

import java.math.BigDecimal;
import java.util.List;

public class PharmacyCatalogService {

    private final PharmacyCatalogRepository catalogRepository;
    private final AuthService authService;
    private final AuditRepository auditRepository;

    public PharmacyCatalogService(
            PharmacyCatalogRepository catalogRepository,
            AuthService authService,
            AuditRepository auditRepository) {
        this.catalogRepository = catalogRepository;
        this.authService = authService;
        this.auditRepository = auditRepository;
    }

    public List<String> getActiveCategories() {
        User actor = requirePermissionIfConfigured(Permission.VIEW_PHARMACY_CATALOG);
        return catalogRepository.findActiveCategories(actor == null ? 1 : actor.getBranchId());
    }

    public void addCategory(String name, String description) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_MEDICINE_CATALOG);
        if (name == null || name.isBlank()) throw new ValidationException("Category name is required.");
        catalogRepository.addCategory(actor == null ? 1 : actor.getBranchId(), name, description);
    }

    public Medicine registerMedicine(Medicine m) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_MEDICINE_CATALOG);
        if (m == null) throw new ValidationException("Medicine details are required.");
        if (m.getSkuCode() == null || m.getSkuCode().isBlank()) throw new ValidationException("Medicine SKU/code is required.");
        if (m.getName() == null || m.getName().isBlank()) throw new ValidationException("Medicine name is required.");
        if (m.getUnitPrice() == null || m.getUnitPrice().signum() < 0) {
            throw new ValidationException("Medicine unit price cannot be negative.");
        }
        if (m.getReorderLevel() < 0) throw new ValidationException("Reorder level cannot be negative.");
        m.setBranchId(actor == null ? 1 : actor.getBranchId());
        m.setUnitPrice(BillingRules.money(m.getUnitPrice()));
        return catalogRepository.createMedicine(m, actor, auditRepository);
    }

    public Medicine updateMedicine(Medicine updated) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_MEDICINE_CATALOG);
        if (updated == null || updated.getMedicineId() <= 0) throw new ValidationException("Valid medicine ID is required.");
        if (updated.getName() == null || updated.getName().isBlank()) throw new ValidationException("Medicine name is required.");
        if (updated.getUnitPrice() == null || updated.getUnitPrice().signum() < 0) {
            throw new ValidationException("Medicine unit price cannot be negative.");
        }
        if (updated.getReorderLevel() < 0) throw new ValidationException("Reorder level cannot be negative.");
        int branchId = actor == null ? 1 : actor.getBranchId();
        Medicine existing = catalogRepository.findMedicineById(branchId, updated.getMedicineId())
                .orElseThrow(() -> new ResourceNotFoundException("Medicine not found."));
        updated.setBranchId(branchId);
        updated.setUnitPrice(BillingRules.money(updated.getUnitPrice()));
        boolean priceChanged = existing.getUnitPrice().compareTo(updated.getUnitPrice()) != 0;
        return catalogRepository.updateMedicine(updated, priceChanged, actor, auditRepository);
    }

    public List<Medicine> searchMedicines(String keyword, boolean includeInactive) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_PHARMACY_CATALOG);
        return catalogRepository.searchMedicines(actor == null ? 1 : actor.getBranchId(), keyword, includeInactive);
    }

    public Medicine getMedicine(int medicineId) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_PHARMACY_CATALOG);
        return catalogRepository.findMedicineById(actor == null ? 1 : actor.getBranchId(), medicineId)
                .orElseThrow(() -> new ResourceNotFoundException("Medicine not found."));
    }

    public Supplier registerSupplier(Supplier s) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_SUPPLIERS);
        validateSupplier(s);
        if (s.getSupplierCode() == null || s.getSupplierCode().isBlank()) {
            throw new ValidationException("Supplier code is required.");
        }
        s.setBranchId(actor == null ? 1 : actor.getBranchId());
        return catalogRepository.createSupplier(s, actor, auditRepository);
    }

    public Supplier updateSupplier(Supplier s) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_SUPPLIERS);
        validateSupplier(s);
        if (s.getSupplierId() <= 0) throw new ValidationException("Valid supplier ID is required.");
        s.setBranchId(actor == null ? 1 : actor.getBranchId());
        return catalogRepository.updateSupplier(s, actor, auditRepository);
    }

    public Supplier setSupplierActive(int supplierId, boolean active) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_SUPPLIERS);
        int branchId = actor == null ? 1 : actor.getBranchId();
        Supplier s = catalogRepository.findSupplierById(branchId, supplierId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found."));
        s.setActive(active);
        return catalogRepository.updateSupplier(s, actor, auditRepository);
    }

    public List<Supplier> searchSuppliers(String keyword, boolean includeInactive) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_SUPPLIERS);
        return catalogRepository.searchSuppliers(actor == null ? 1 : actor.getBranchId(), keyword, includeInactive);
    }

    public List<MedicineBatch> getBatchesForMedicine(int medicineId, boolean onlySellable) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_PHARMACY_CATALOG);
        return catalogRepository.findBatchesByMedicine(actor == null ? 1 : actor.getBranchId(), medicineId, onlySellable);
    }

    private void validateSupplier(Supplier s) {
        if (s == null) throw new ValidationException("Supplier details are required.");
        if (s.getBusinessName() == null || s.getBusinessName().isBlank()) {
            throw new ValidationException("Supplier business name is required.");
        }
        if (s.getContactNumber() == null || s.getContactNumber().isBlank()) {
            throw new ValidationException("Supplier contact number is required.");
        }
    }

    private User requirePermissionIfConfigured(Permission permission) {
        if (authService == null) return null;
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }
}
