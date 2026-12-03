package com.hms.service;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.IpdRepository;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

public class IpdService {
    private final IpdRepository ipdRepository;
    private final BillingService billingService;

    public IpdService() {
        this(new IpdRepository(), new BillingService());
    }

    public IpdService(IpdRepository ipdRepository, BillingService billingService) {
        this.ipdRepository = ipdRepository;
        this.billingService = billingService;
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
}
