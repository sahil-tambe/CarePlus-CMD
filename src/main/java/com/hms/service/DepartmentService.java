package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.Department;
import com.hms.model.User;
import com.hms.repository.AuditRepository;
import com.hms.repository.DepartmentRepository;
import com.hms.security.Permission;

import java.util.List;
import java.util.Locale;

public class DepartmentService {

    private final DepartmentRepository departmentRepository;
    private final AuthService authService;
    private final AuditRepository auditRepository;

    public DepartmentService(
            DepartmentRepository departmentRepository,
            AuthService authService,
            AuditRepository auditRepository) {
        this.departmentRepository = departmentRepository;
        this.authService = authService;
        this.auditRepository = auditRepository;
    }

    public List<Department> getDepartments(boolean activeOnly) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_DOCTOR_AVAILABILITY);
        int branchId = actor == null ? 1 : actor.getBranchId();
        return departmentRepository.findAll(branchId, activeOnly);
    }

    public List<Department> searchDepartments(String keyword) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_DOCTOR_AVAILABILITY);
        int branchId = actor == null ? 1 : actor.getBranchId();
        if (keyword == null || keyword.isBlank()) {
            return departmentRepository.findAll(branchId, false);
        }
        return departmentRepository.search(branchId, keyword);
    }

    public Department createDepartment(String code, String name, String description) {
        User admin = requirePermissionIfConfigured(Permission.MANAGE_DEPARTMENTS);
        int branchId = admin == null ? 1 : admin.getBranchId();

        String cleanCode = validateCode(code);
        String cleanName = validateName(name);

        if (departmentRepository.existsCodeOrName(branchId, cleanCode, cleanName, null)) {
            throw new ValidationException("Department code or name already exists.");
        }

        Department dept = new Department();
        dept.setBranchId(branchId);
        dept.setCode(cleanCode);
        dept.setName(cleanName);
        dept.setDescription(description == null ? null : description.trim());
        dept.setActive(true);
        return departmentRepository.create(dept, admin, auditRepository);
    }

    public void updateDepartment(int departmentId, String code, String name, String description) {
        User admin = requirePermissionIfConfigured(Permission.MANAGE_DEPARTMENTS);
        int branchId = admin == null ? 1 : admin.getBranchId();
        if (departmentId <= 0) {
            throw new ValidationException("Department ID must be positive.");
        }

        Department existing = departmentRepository.findById(branchId, departmentId)
                .orElseThrow(() -> new ValidationException("Department not found."));

        String cleanCode = validateCode(code);
        String cleanName = validateName(name);

        if (departmentRepository.existsCodeOrName(branchId, cleanCode, cleanName, departmentId)) {
            throw new ValidationException("Another department already uses this code or name.");
        }

        existing.setCode(cleanCode);
        existing.setName(cleanName);
        existing.setDescription(description == null ? null : description.trim());

        if (!departmentRepository.update(existing, admin, auditRepository)) {
            throw new ValidationException("Department could not be updated.");
        }
    }

    public void setDepartmentActiveStatus(int departmentId, boolean active) {
        User admin = requirePermissionIfConfigured(Permission.MANAGE_DEPARTMENTS);
        int branchId = admin == null ? 1 : admin.getBranchId();
        if (departmentId <= 0) {
            throw new ValidationException("Department ID must be positive.");
        }

        Department existing = departmentRepository.findById(branchId, departmentId)
                .orElseThrow(() -> new ValidationException("Department not found."));
        if (existing.isActive() == active) {
            throw new ValidationException("Department is already " + (active ? "active." : "inactive."));
        }

        if (!active && departmentRepository.hasActiveDoctors(branchId, departmentId)) {
            throw new ValidationException(
                    "Cannot deactivate department while active doctors are assigned to it.");
        }

        if (!departmentRepository.updateStatus(branchId, departmentId, active, admin, auditRepository)) {
            throw new ValidationException("Department status could not be updated.");
        }
    }

    private String validateCode(String code) {
        if (code == null || code.trim().isEmpty()) {
            throw new ValidationException("Department code is required.");
        }
        String clean = code.trim().toUpperCase(Locale.ROOT);
        if (!clean.matches("^[A-Z0-9_-]{2,20}$")) {
            throw new ValidationException("Department code must be 2-20 alphanumeric characters (_ or - allowed).");
        }
        return clean;
    }

    private String validateName(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new ValidationException("Department name is required.");
        }
        String clean = name.trim();
        if (clean.length() < 2 || clean.length() > 100) {
            throw new ValidationException("Department name must be between 2 and 100 characters.");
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
