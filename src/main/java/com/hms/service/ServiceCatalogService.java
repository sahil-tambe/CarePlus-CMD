package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.HospitalService;
import com.hms.model.User;
import com.hms.repository.AuditRepository;
import com.hms.repository.ServiceCatalogRepository;
import com.hms.security.Permission;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

public class ServiceCatalogService {

    private final ServiceCatalogRepository repository;
    private final AuthService authService;
    private final AuditRepository auditRepository;

    public ServiceCatalogService(
            ServiceCatalogRepository repository,
            AuthService authService,
            AuditRepository auditRepository) {
        this.repository = repository;
        this.authService = authService;
        this.auditRepository = auditRepository;
    }

    public List<HospitalService> getServices(boolean activeOnly) {
        User actor = requirePermissionIfConfigured(Permission.CREATE_INVOICE);
        int branchId = actor == null ? 1 : actor.getBranchId();
        return repository.findAll(branchId, activeOnly);
    }

    public List<HospitalService> searchServices(String keyword) {
        User actor = requirePermissionIfConfigured(Permission.CREATE_INVOICE);
        int branchId = actor == null ? 1 : actor.getBranchId();
        if (keyword == null || keyword.isBlank()) {
            return repository.findAll(branchId, true);
        }
        return repository.search(branchId, keyword);
    }

    public HospitalService createService(
            String code, String name, String category, String description,
            BigDecimal price, BigDecimal taxRatePercent, Integer departmentId) {
        User admin = requirePermissionIfConfigured(Permission.MANAGE_SERVICES);
        int branchId = admin == null ? 1 : admin.getBranchId();

        String cleanCode = validateCode(code);
        if (name == null || name.trim().length() < 2 || name.trim().length() > 150) {
            throw new ValidationException("Service name must be between 2 and 150 characters.");
        }
        if (category == null || category.trim().isEmpty()) {
            throw new ValidationException("Service category is required.");
        }
        BigDecimal safePrice = BillingRules.money(price);
        BigDecimal safeTax = taxRatePercent == null ? BigDecimal.ZERO : BillingRules.money(taxRatePercent);
        if (safeTax.compareTo(new BigDecimal("100.00")) > 0) {
            throw new ValidationException("Tax rate percent cannot exceed 100.");
        }

        if (repository.existsCode(branchId, cleanCode, null)) {
            throw new ValidationException("Service code already exists: " + cleanCode);
        }

        HospitalService svc = new HospitalService();
        svc.setBranchId(branchId);
        svc.setServiceCode(cleanCode);
        svc.setServiceName(name.trim());
        svc.setCategory(category.trim().toUpperCase(Locale.ROOT));
        svc.setDescription(description == null ? null : description.trim());
        svc.setStandardPrice(safePrice);
        svc.setTaxRatePercent(safeTax);
        svc.setDepartmentId(departmentId);
        svc.setActive(true);
        return repository.create(svc, admin, auditRepository);
    }

    public void updateServicePrice(int serviceId, BigDecimal newPrice, BigDecimal taxRatePercent) {
        User admin = requirePermissionIfConfigured(Permission.MANAGE_SERVICES);
        int branchId = admin == null ? 1 : admin.getBranchId();
        if (serviceId <= 0) {
            throw new ValidationException("Service ID must be positive.");
        }
        BigDecimal safePrice = BillingRules.money(newPrice);
        BigDecimal safeTax = taxRatePercent == null ? BigDecimal.ZERO : BillingRules.money(taxRatePercent);
        if (safeTax.compareTo(new BigDecimal("100.00")) > 0) {
            throw new ValidationException("Tax rate percent cannot exceed 100.");
        }
        if (!repository.updatePrice(branchId, serviceId, safePrice, safeTax, admin, auditRepository)) {
            throw new ValidationException("Hospital service not found.");
        }
    }

    public void setServiceActiveStatus(int serviceId, boolean active) {
        User admin = requirePermissionIfConfigured(Permission.MANAGE_SERVICES);
        int branchId = admin == null ? 1 : admin.getBranchId();
        HospitalService existing = repository.findById(branchId, serviceId)
                .orElseThrow(() -> new ValidationException("Hospital service not found."));
        if (existing.isActive() == active) {
            throw new ValidationException("Service is already " + (active ? "active." : "inactive."));
        }
        if (!repository.updateStatus(branchId, serviceId, active, admin, auditRepository)) {
            throw new ValidationException("Failed to update service status.");
        }
    }

    private String validateCode(String code) {
        if (code == null || code.trim().isEmpty()) {
            throw new ValidationException("Service code is required.");
        }
        String clean = code.trim().toUpperCase(Locale.ROOT);
        if (!clean.matches("^[A-Z0-9_-]{2,30}$")) {
            throw new ValidationException("Service code must be 2-30 alphanumeric characters (_ or - allowed).");
        }
        return clean;
    }

    private User requirePermissionIfConfigured(Permission permission) {
        if (authService == null) {
            return null;
        }
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }
}
