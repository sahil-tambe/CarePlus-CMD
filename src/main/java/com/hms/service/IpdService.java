package com.hms.service;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AuditRepository;
import com.hms.repository.IpdRepository;
import com.hms.security.Permission;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

public class IpdService {
    private final IpdRepository ipdRepository;
    private final BillingService billingService;
    private final AuthService authService;
    private final AuditRepository auditRepository;

    public IpdService() {
        this(new IpdRepository(), new BillingService(), null, null);
    }

    public IpdService(IpdRepository ipdRepository, BillingService billingService) {
        this(ipdRepository, billingService, null, null);
    }

    public IpdService(
            IpdRepository ipdRepository,
            BillingService billingService,
            AuthService authService,
            AuditRepository auditRepository) {
        this.ipdRepository = ipdRepository;
        this.billingService = billingService;
        this.authService = authService;
        this.auditRepository = auditRepository;
    }

    public List<Bed> getAvailableBeds(int branchId) {
        return ipdRepository.findAvailableBeds(branchId);
    }

    public Bed getBedById(int bedId) {
        if (bedId <= 0) {
            throw new ValidationException("Bed ID must be a positive integer.");
        }
        return ipdRepository.findBedById(bedId);
    }

    public Bed findBedById(int bedId) {
        return getBedById(bedId);
    }

    public List<IpdAdmission> getActiveAdmissions() {
        return ipdRepository.findActiveAdmissions();
    }

    public Optional<IpdAdmission> findActiveAdmissionById(int admissionId) {
        if (admissionId <= 0) {
            throw new ValidationException("Admission ID must be a positive integer.");
        }
        return ipdRepository.findActiveAdmissionById(admissionId);
    }

    public Optional<IpdAdmission> findActiveAdmissionByPatient(int patientId) {
        if (patientId <= 0) {
            throw new ValidationException("Patient ID must be a positive integer.");
        }
        return ipdRepository.findActiveAdmissionByPatient(patientId);
    }

    public IpdAdmission admitPatient(int patientId, int doctorId, int bedId, String notes) {
        if (patientId <= 0) {
            throw new ValidationException("Patient ID must be a positive integer.");
        }
        if (doctorId <= 0) {
            throw new ValidationException("Doctor ID must be a positive integer.");
        }
        if (bedId <= 0) {
            throw new ValidationException("Bed ID must be a positive integer.");
        }
        return ipdRepository.admitPatient(patientId, doctorId, bedId, notes);
    }

    public long calculateBillableDays(LocalDateTime admittedAt, LocalDateTime dischargedAt) {
        if (admittedAt == null || dischargedAt == null) {
            return 1L;
        }
        if (dischargedAt.isBefore(admittedAt)) {
            throw new ValidationException("Discharge time cannot be before admission time.");
        }
        Duration stay = Duration.between(admittedAt, dischargedAt);
        long days = stay.toDays();
        return Math.max(1, days + (stay.minusDays(days).isZero() ? 0 : 1));
    }

    public Invoice dischargeAndGenerateBill(int branchId,
            int admissionId,
            BigDecimal paymentNow,
            PaymentMode paymentMode,
            String referenceNo,
            Integer actorUserId) {
        return dischargeAndGenerateBill(branchId, admissionId, Collections.emptyList(),
                BigDecimal.ZERO, BigDecimal.ZERO, paymentNow, paymentMode, referenceNo, actorUserId);
    }

    public Invoice dischargeAndGenerateBill(int branchId,
            int admissionId,
            List<InvoiceItem> extraProceduresOrPharmacy,
            BigDecimal discount,
            BigDecimal waivedAmount,
            BigDecimal paymentNow,
            PaymentMode paymentMode,
            String referenceNo,
            Integer actorUserId) {

        if (admissionId <= 0) {
            throw new ValidationException("Admission ID must be a positive integer.");
        }
        if (discount != null && discount.compareTo(BigDecimal.ZERO) < 0) {
            throw new ValidationException("Discount amount cannot be negative.");
        }
        if (waivedAmount != null && waivedAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new ValidationException("Waived amount cannot be negative.");
        }
        if (paymentNow != null && paymentNow.compareTo(BigDecimal.ZERO) < 0) {
            throw new ValidationException("Payment amount cannot be negative.");
        }

        BigDecimal safeDiscount = discount == null ? BigDecimal.ZERO : discount;
        BigDecimal safeWaived = waivedAmount == null ? BigDecimal.ZERO : waivedAmount;
        BigDecimal safePayment = paymentNow == null ? BigDecimal.ZERO : paymentNow;

        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // 1. Locate active admission
                IpdAdmission adm = ipdRepository.findActiveAdmissionById(conn, admissionId)
                        .orElseThrow(() -> new ResourceNotFoundException("Active admission not found with ID: " + admissionId));

                // 2. Fetch bed details
                Bed bed = ipdRepository.findBedById(conn, adm.getBedId());
                LocalDateTime dischargeTime = LocalDateTime.now();
                long days = calculateBillableDays(adm.getAdmittedAt(), dischargeTime);

                // 3. Atomically discharge admission and release bed
                ipdRepository.markDischargedAndReleaseBed(conn, admissionId, bed.getBedId(), dischargeTime);

                // 4. Build line items
                List<InvoiceItem> allItems = new ArrayList<>();
                InvoiceItem bedItem = new InvoiceItem();
                bedItem.setItemType("BED_CHARGE");
                String ward = bed.getWardName() == null ? "Ward" : bed.getWardName();
                String bedNo = bed.getBedNumber() == null ? String.valueOf(bed.getBedId()) : bed.getBedNumber();
                bedItem.setDescription(ward + " - Bed " + bedNo + " (" + days + " day(s))");
                bedItem.setQuantity((int) days);
                bedItem.setUnitPrice(bed.getDailyRate() != null ? bed.getDailyRate() : BigDecimal.ZERO);
                allItems.add(bedItem);

                if (extraProceduresOrPharmacy != null && !extraProceduresOrPharmacy.isEmpty()) {
                    allItems.addAll(extraProceduresOrPharmacy);
                }

                // 5. Atomically create invoice & record payment within the SAME database transaction
                Invoice invoice = billingService.createInvoiceAndRecordPayment(
                        conn,
                        branchId,
                        adm.getPatientId(),
                        null,
                        admissionId,
                        allItems,
                        safeDiscount,
                        safeWaived,
                        safePayment,
                        paymentMode,
                        referenceNo,
                        actorUserId);

                conn.commit();
                return invoice;

            } catch (Exception ex) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackEx) {
                    // ignore secondary error
                }
                if (ex instanceof ValidationException ve) {
                    throw ve;
                }
                if (ex instanceof ResourceNotFoundException re) {
                    throw re;
                }
                throw new DatabaseException("Failed to atomically discharge and bill admission #" + admissionId, ex);
            } finally {
                try {
                    conn.setAutoCommit(true);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException e) {
            throw new DatabaseException("Database connection error during IPD discharge.", e);
        }
    }

    public IpdAdmission admitPatientAdvanced(IpdAdmission req) {
        User actor = requirePermissionIfConfigured(Permission.IPD_ADMISSION);
        if (req == null || req.getPatientId() <= 0 || req.getDoctorId() <= 0 || req.getBedId() <= 0) {
            throw new ValidationException("Valid patient, doctor, and bed IDs are required.");
        }
        return ipdRepository.admitPatientAdvanced(req, actor, auditRepository);
    }

    public IpdAdmission transferPatient(int admissionId, int destBedId, Integer newTreatingDoctorId, String reason) {
        User actor = requirePermissionIfConfigured(Permission.TRANSFER_PATIENT);
        if (reason == null || reason.isBlank()) throw new ValidationException("Transfer reason is required.");
        return ipdRepository.transferPatient(1, admissionId, destBedId, newTreatingDoctorId, reason.trim(), actor, auditRepository);
    }

    public List<BedOccupancyRecord> getOccupancyHistory(int admissionId) {
        requirePermissionIfConfigured(Permission.VIEW_INPATIENT);
        return ipdRepository.getOccupancyHistory(admissionId);
    }

    public List<IpdAdmission> searchAdmissions(String keyword) {
        requirePermissionIfConfigured(Permission.VIEW_INPATIENT);
        return ipdRepository.searchAdmissions(keyword);
    }

    public Optional<IpdAdmission> findAdmissionById(int admissionId) {
        requirePermissionIfConfigured(Permission.VIEW_INPATIENT);
        return ipdRepository.findAdmissionById(admissionId);
    }

    public IpdCharge postIpdCharge(IpdCharge charge, boolean prescriptionConfirmed) {
        User actor = requirePermissionIfConfigured(Permission.POST_IPD_CHARGES);
        if (charge == null || charge.getAdmissionId() <= 0) throw new ValidationException("Valid admission ID is required.");
        if (charge.getQuantity() <= 0) throw new ValidationException("Quantity must be positive.");
        if (charge.getUnitPrice() != null && charge.getUnitPrice().signum() < 0) {
            throw new ValidationException("Unit price cannot be negative.");
        }
        if (charge.getServiceId() == null && charge.getMedicineId() == null
                && (charge.getDescription() == null || charge.getDescription().isBlank())) {
            throw new ValidationException("Charge description is required.");
        }
        return ipdRepository.postIpdCharge(charge, prescriptionConfirmed, actor, auditRepository);
    }

    public IpdAdvance collectAdvance(IpdAdvance adv) {
        User actor = requirePermissionIfConfigured(Permission.COLLECT_IPD_ADVANCE);
        if (adv == null || adv.getAdmissionId() <= 0) throw new ValidationException("Valid admission ID is required.");
        if (adv.getAmount() == null || adv.getAmount().signum() <= 0) {
            throw new ValidationException("Advance amount must be positive.");
        }
        if (adv.getPaymentMode() == null) throw new ValidationException("Payment mode is required.");
        adv.setAmount(BillingRules.money(adv.getAmount()));
        return ipdRepository.collectAdvance(adv, actor, auditRepository);
    }

    public IpdFinancialSummary getAdmissionFinancialSummary(int admissionId) {
        requirePermissionIfConfigured(Permission.VIEW_IPD_FINANCIALS);
        return ipdRepository.getAdmissionFinancialSummary(admissionId);
    }

    public IpdAdmission requestDischarge(int admissionId) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_INPATIENT);
        return ipdRepository.updateDischargeStage(1, admissionId, AdmissionStatus.DISCHARGE_REQUESTED, actor, auditRepository);
    }

    public IpdAdmission authorizeClinicalDischarge(int admissionId) {
        User doctor = requirePermissionIfConfigured(Permission.AUTHORIZE_CLINICAL_DISCHARGE);
        return ipdRepository.updateDischargeStage(1, admissionId, AdmissionStatus.DISCHARGE_AUTHORIZED, doctor, auditRepository);
    }

    public Invoice finalizeIpdBilling(int admissionId, BigDecimal paymentNow, PaymentMode mode, String referenceNo) {
        User actor = requirePermissionIfConfigured(Permission.PROCESS_ADMIN_DISCHARGE);
        return ipdRepository.finalizeIpdBilling(1, admissionId, paymentNow, mode, referenceNo, actor, billingService, auditRepository);
    }

    public IpdAdmission completeAdminDischarge(int admissionId) {
        User actor = requirePermissionIfConfigured(Permission.PROCESS_ADMIN_DISCHARGE);
        return ipdRepository.completeAdminDischarge(1, admissionId, actor, auditRepository);
    }

    public void recordDischargeDocument(int admissionId, String docNo, String pdfPath) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_INPATIENT);
        ipdRepository.recordDischargeDocument(1, admissionId, docNo, pdfPath, actor, auditRepository);
    }

    public IpdDashboardSummary getDashboardSummary() {
        requirePermissionIfConfigured(Permission.VIEW_INPATIENT);
        return ipdRepository.getDashboardSummary(1);
    }

    public IpdAnalyticsReport getAnalyticsReport(LocalDate from, LocalDate to) {
        requirePermissionIfConfigured(Permission.VIEW_IPD_REPORTS);
        return ipdRepository.getAnalyticsReport(1, from, to);
    }

    private User requirePermissionIfConfigured(Permission permission) {
        if (authService == null) return null;
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }
}
