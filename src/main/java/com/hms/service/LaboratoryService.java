package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AuditRepository;
import com.hms.repository.LaboratoryRepository;
import com.hms.security.Permission;

import java.util.List;

public class LaboratoryService {

    private final LaboratoryRepository repository;
    private final AuthService authService;
    private final AuditRepository auditRepository;

    public LaboratoryService(
            LaboratoryRepository repository,
            AuthService authService,
            AuditRepository auditRepository) {
        this.repository = repository;
        this.authService = authService;
        this.auditRepository = auditRepository;
    }

    public List<LabTest> getActiveTests() {
        User actor = requirePermissionIfConfigured(Permission.VIEW_LAB_OPERATIONS);
        return repository.findActiveTests(actor == null ? 1 : actor.getBranchId());
    }

    public LabTest createTest(LabTest t) {
        User actor = requirePermissionIfConfigured(Permission.MANAGE_LAB_CATALOG);
        if (t == null || t.getTestCode() == null || t.getTestCode().isBlank()
                || t.getTestName() == null || t.getTestName().isBlank()) {
            throw new ValidationException("Lab test code and name are required.");
        }
        if (t.getPrice() == null || t.getPrice().signum() < 0) {
            throw new ValidationException("Lab test price cannot be negative.");
        }
        t.setBranchId(actor == null ? 1 : actor.getBranchId());
        t.setPrice(BillingRules.money(t.getPrice()));
        return repository.createTest(t);
    }

    public LabOrder createOrder(LabOrder order, List<Integer> testIds) {
        User actor = requirePermissionIfConfigured(Permission.ORDER_LAB_TEST);
        if (order == null || order.getPatientId() <= 0 || order.getOrderingDoctorId() <= 0) {
            throw new ValidationException("Valid patient and ordering doctor IDs are required.");
        }
        if (testIds == null || testIds.isEmpty()) {
            throw new ValidationException("At least one lab test must be selected.");
        }
        order.setBranchId(actor == null ? 1 : actor.getBranchId());
        return repository.createOrder(order, testIds, actor, auditRepository);
    }

    public LabSpecimen collectSpecimen(int orderId, int patientId, String specimenType, Integer recollectionOfId) {
        User actor = requirePermissionIfConfigured(Permission.COLLECT_SPECIMEN);
        if (specimenType == null || specimenType.isBlank()) {
            throw new ValidationException("Specimen type is required.");
        }
        return repository.collectSpecimen(
                actor == null ? 1 : actor.getBranchId(), orderId, patientId,
                specimenType.trim(), recollectionOfId, actor, auditRepository);
    }

    public LabSpecimen receiveSpecimen(int specimenId) {
        User actor = requirePermissionIfConfigured(Permission.ENTER_LAB_RESULT);
        return repository.updateSpecimenStatus(actor == null ? 1 : actor.getBranchId(), specimenId, true, null, actor);
    }

    public LabSpecimen rejectSpecimen(int specimenId, String reason) {
        User actor = requirePermissionIfConfigured(Permission.ENTER_LAB_RESULT);
        if (reason == null || reason.isBlank()) throw new ValidationException("Specimen rejection reason is required.");
        return repository.updateSpecimenStatus(actor == null ? 1 : actor.getBranchId(), specimenId, false, reason.trim(), actor);
    }

    public LabResult enterResult(LabResult res) {
        User tech = requirePermissionIfConfigured(Permission.ENTER_LAB_RESULT);
        if (res == null || res.getOrderItemId() <= 0 || res.getResultValue() == null || res.getResultValue().isBlank()) {
            throw new ValidationException("Valid order item ID and result value are required.");
        }
        res.setBranchId(tech == null ? 1 : tech.getBranchId());
        return repository.enterResult(res, tech, auditRepository);
    }

    public LabResult verifyResult(int resultId) {
        User verifier = requirePermissionIfConfigured(Permission.VERIFY_LAB_RESULT);
        return repository.verifyResult(verifier == null ? 1 : verifier.getBranchId(), resultId, verifier, auditRepository);
    }

    public LabOrder releaseOrderReport(int orderId) {
        User verifier = requirePermissionIfConfigured(Permission.RELEASE_LAB_REPORT);
        return repository.releaseOrderReport(verifier == null ? 1 : verifier.getBranchId(), orderId, verifier, auditRepository);
    }

    public LabResult amendVerifiedResult(int parentResultId, String newValue, String unit, String reason) {
        User verifier = requirePermissionIfConfigured(Permission.VERIFY_LAB_RESULT);
        if (newValue == null || newValue.isBlank()) throw new ValidationException("New result value is required.");
        if (reason == null || reason.trim().length() < 3) throw new ValidationException("Amendment reason is required.");
        return repository.amendVerifiedResult(
                verifier == null ? 1 : verifier.getBranchId(), parentResultId, newValue.trim(), unit, reason.trim(), verifier, auditRepository);
    }

    public List<LabOrder> getOrders(Integer patientId, boolean onlyPending) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_LAB_OPERATIONS);
        return repository.findOrders(actor == null ? 1 : actor.getBranchId(), patientId, onlyPending);
    }

    public List<LabResult> getResultsForOrder(int orderId) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_LAB_OPERATIONS);
        return repository.findResultsByOrder(actor == null ? 1 : actor.getBranchId(), orderId);
    }

    private User requirePermissionIfConfigured(Permission permission) {
        if (authService == null) return null;
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }
}
