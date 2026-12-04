package com.hms.service;

import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AuditRepository;
import com.hms.repository.PrescriptionRepository;
import com.hms.security.Permission;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public class PrescriptionService {

    private final PrescriptionRepository repository;
    private final BillingService billingService;
    private final AuthService authService;
    private final AuditRepository auditRepository;

    public PrescriptionService(
            PrescriptionRepository repository,
            BillingService billingService,
            AuthService authService,
            AuditRepository auditRepository) {
        this.repository = repository;
        this.billingService = billingService;
        this.authService = authService;
        this.auditRepository = auditRepository;
    }

    public Prescription createDraft(Prescription rx) {
        User clinician = requirePermissionIfConfigured(Permission.CREATE_PRESCRIPTION);
        if (rx == null || rx.getPatientId() <= 0 || rx.getPrescribingDoctorId() <= 0) {
            throw new ValidationException("Valid patient and prescribing doctor IDs are required.");
        }
        if (rx.getItems() == null || rx.getItems().isEmpty()) {
            throw new ValidationException("Prescription must contain at least one item.");
        }
        for (PrescriptionItem it : rx.getItems()) {
            if (it.getPrescribedQty() <= 0) throw new ValidationException("Prescribed quantity must be positive.");
            if (it.getDosageInstructions() == null || it.getDosageInstructions().isBlank()) {
                throw new ValidationException("Clinician-entered dosage instructions are required for every item.");
            }
            if ((it.getMedicineId() == null)
                    && (it.getMedicineNameSnapshot() == null || it.getMedicineNameSnapshot().isBlank())) {
                throw new ValidationException("Medicine ID or medicine name is required.");
            }
        }
        rx.setBranchId(clinician == null ? 1 : clinician.getBranchId());
        return repository.createDraft(rx, clinician, auditRepository);
    }

    public Prescription finalizePrescription(int prescriptionId) {
        User clinician = requirePermissionIfConfigured(Permission.FINALIZE_PRESCRIPTION);
        return repository.finalizePrescription(
                clinician == null ? 1 : clinician.getBranchId(), prescriptionId, clinician, auditRepository);
    }

    public Prescription cancelPrescription(int prescriptionId, String reason) {
        User clinician = requirePermissionIfConfigured(Permission.AMEND_PRESCRIPTION);
        if (reason == null || reason.isBlank()) throw new ValidationException("Cancellation reason is required.");
        return repository.cancelPrescription(
                clinician == null ? 1 : clinician.getBranchId(), prescriptionId, reason.trim(), clinician, auditRepository);
    }

    public Invoice dispensePrescription(
            int prescriptionId, Map<Integer, Integer> rxItemQtyMap,
            BigDecimal initialPayment, PaymentMode mode, String refNo) {
        User pharmacist = requirePermissionIfConfigured(Permission.DISPENSE_PRESCRIPTION);
        if (rxItemQtyMap == null || rxItemQtyMap.isEmpty()) {
            throw new ValidationException("Select at least one prescription item to dispense.");
        }
        return repository.dispenseFromPrescription(
                pharmacist == null ? 1 : pharmacist.getBranchId(),
                prescriptionId, rxItemQtyMap, initialPayment, mode, refNo,
                pharmacist, billingService, auditRepository);
    }

    public List<Prescription> getPrescriptionsForPatient(int patientId) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_CLINICAL_RECORDS);
        return repository.findByPatient(actor == null ? 1 : actor.getBranchId(), patientId);
    }

    public Prescription getPrescription(int prescriptionId) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_CLINICAL_RECORDS);
        return repository.findById(actor == null ? 1 : actor.getBranchId(), prescriptionId)
                .orElseThrow(() -> new ResourceNotFoundException("Prescription not found."));
    }

    private User requirePermissionIfConfigured(Permission permission) {
        if (authService == null) return null;
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }
}
