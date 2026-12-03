package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.PatientRepository;
import com.hms.security.Permission;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class PatientService {
    private final PatientRepository patientRepository;
    private final AuthService authService;
    private final AuditService auditService;

    public PatientService(PatientRepository patientRepository) {
        this(patientRepository, null, null);
    }

    public PatientService(
            PatientRepository patientRepository,
            AuthService authService,
            AuditService auditService) {
        this.patientRepository = patientRepository;
        this.authService = authService;
        this.auditService = auditService;
    }

    public Patient registerPatient(Patient patient, boolean allowDuplicateOverride) {
        User actor = requirePermissionIfAuthConfigured(Permission.REGISTER_PATIENT);

        validateAndNormalizeDemographics(patient, true);

        // Duplicate Check (Same Phone+Name, ABHA, or Name+DOB)
        List<Patient> potentialDuplicates = findPotentialDuplicates(patient);
        boolean exactDup = patientRepository.existsDuplicate(patient.getPhone(), patient.getFullName());
        boolean abhaDup = patient.getAbhaId() != null && potentialDuplicates.stream()
                .anyMatch(existing -> patient.getAbhaId().equals(existing.getAbhaId()));

        if (abhaDup) {
            throw new ValidationException(
                    "Duplicate ABHA ID: A patient with this ABHA number is already registered.");
        }

        if (!allowDuplicateOverride && exactDup) {
            throw new ValidationException(
                    "Duplicate patient warning: A patient with name '" + patient.getFullName()
                            + "' and phone '" + patient.getPhone()
                            + "' already exists. Enable duplicate override if intentional.");
        }

        if (actor != null) {
            patient.setRegisteredBy(actor.getUserId());
            patient.setUpdatedBy(actor.getUserId());
        }
        patient.setActive(true);

        Patient saved = patientRepository.save(patient);

        if (allowDuplicateOverride && (!potentialDuplicates.isEmpty() || exactDup)) {
            auditPatient(actor, AuditAction.PATIENT_DUPLICATE_OVERRIDE, saved.getPatientId(),
                    "uhid=" + saved.getUhid());
        } else {
            auditPatient(actor, AuditAction.PATIENT_REGISTERED, saved.getPatientId(),
                    "uhid=" + saved.getUhid());
        }

        return saved;
    }

    public Patient registerPatient(String fullName, String phone, int age, Gender gender,
                                   String abhaId, String bloodGroup, String allergies,
                                   String referralSource, String address) {
        Patient p = new Patient();
        p.setFullName(fullName);
        p.setPhone(phone);
        p.setAge(age);
        p.setGender(gender);
        p.setAbhaId(abhaId);
        p.setBloodGroup(bloodGroup);
        p.setAllergies(allergies);
        p.setReferralSource(referralSource);
        p.setAddress(address);
        return registerPatient(p, false);
    }

    public List<Patient> findPotentialDuplicates(Patient candidate) {
        if (candidate == null) {
            return Collections.emptyList();
        }
        String phone = candidate.getPhone() == null ? null : normalizeOptionalPhone(candidate.getPhone(), false);
        String name = candidate.getFullName() == null ? "" : candidate.getFullName().trim();
        String abha = normalizeOptionalAbha(candidate.getAbhaId());
        return patientRepository.findPotentialDuplicates(phone, name, candidate.getDateOfBirth(), abha);
    }

    public Patient findByUhid(String uhid) {
        requirePermissionIfAuthConfigured(Permission.SEARCH_PATIENT);
        if (uhid == null || uhid.trim().isEmpty()) {
            throw new ValidationException("UHID cannot be blank.");
        }
        return patientRepository.findByUhid(uhid.trim())
                .orElseThrow(() -> new ValidationException("No patient found with UHID: " + uhid.trim()));
    }

    public Patient findById(int patientId) {
        requirePermissionIfAuthConfigured(Permission.VIEW_PATIENT_PROFILE);
        if (patientId <= 0) {
            throw new ValidationException("Patient ID must be positive.");
        }
        return patientRepository.findById(patientId)
                .orElseThrow(() -> new ValidationException("No patient found with ID: " + patientId));
    }

    public List<Patient> searchPatients(String keyword) {
        return searchPatients(keyword, 0, 50, true);
    }

    public List<Patient> searchPatients(String keyword, int page, int pageSize, boolean includeInactive) {
        requirePermissionIfAuthConfigured(Permission.SEARCH_PATIENT);
        if (keyword == null || keyword.trim().isEmpty()) {
            return Collections.emptyList();
        }
        int safePageSize = Math.max(1, Math.min(pageSize, 50));
        int safePage = Math.max(0, page);
        return patientRepository.searchPaged(keyword.trim(), includeInactive, safePageSize, safePage * safePageSize);
    }

    public Patient updatePatient(Patient updated, LocalDateTime expectedUpdatedAt) {
        User actor = requirePermissionIfAuthConfigured(Permission.UPDATE_PATIENT);
        if (updated == null || updated.getPatientId() <= 0) {
            throw new ValidationException("Valid patient ID is required for update.");
        }

        Patient existing = patientRepository.findById(updated.getPatientId())
                .orElseThrow(() -> new ValidationException("Patient not found."));

        // Preserve immutable UHID
        updated.setUhid(existing.getUhid());
        validateAndNormalizeDemographics(updated, false);

        // Check ABHA uniqueness if changed
        if (updated.getAbhaId() != null) {
            List<Patient> matches = patientRepository.findPotentialDuplicates(
                    null, "", null, updated.getAbhaId());
            boolean conflictsWithOther = matches.stream()
                    .anyMatch(m -> m.getPatientId() != updated.getPatientId()
                            && updated.getAbhaId().equals(m.getAbhaId()));
            if (conflictsWithOther) {
                throw new ValidationException("ABHA ID is already assigned to another patient.");
            }
        }

        if (actor != null) {
            updated.setUpdatedBy(actor.getUserId());
        }

        LocalDateTime lockTimestamp = expectedUpdatedAt != null ? expectedUpdatedAt : existing.getUpdatedAt();
        boolean saved = patientRepository.updatePatient(updated, lockTimestamp);
        if (!saved) {
            throw new ValidationException(
                    "Patient record was modified concurrently by another user. Please reload and try again.");
        }

        auditPatient(actor, AuditAction.PATIENT_UPDATED, updated.getPatientId(),
                "uhid=" + existing.getUhid());

        return patientRepository.findById(updated.getPatientId())
                .orElse(updated);
    }

    public PatientHistorySummary getPatientHistory(int patientId) {
        requirePermissionIfAuthConfigured(Permission.VIEW_PATIENT_HISTORY);
        if (patientId <= 0) {
            throw new ValidationException("Patient ID must be positive.");
        }

        Patient patient = patientRepository.findById(patientId)
                .orElseThrow(() -> new ValidationException("Patient not found."));

        List<Appointment> appointments = patientRepository.findAppointmentsByPatient(patientId, 25);
        List<Invoice> invoices = patientRepository.findInvoicesByPatient(patientId, 25);
        List<IpdAdmission> ipdAdmissions = patientRepository.findIpdAdmissionsByPatient(patientId, 25);

        BigDecimal totalBilled = BigDecimal.ZERO;
        BigDecimal totalPaid = BigDecimal.ZERO;
        BigDecimal totalOutstanding = BigDecimal.ZERO;

        for (Invoice inv : invoices) {
            if (inv.getStatus() != InvoiceStatus.WAIVED) {
                if (inv.getTotalAmount() != null) {
                    totalBilled = totalBilled.add(inv.getTotalAmount());
                }
                if (inv.getPaidAmount() != null) {
                    totalPaid = totalPaid.add(inv.getPaidAmount());
                }
                if (inv.getBalanceDue() != null) {
                    totalOutstanding = totalOutstanding.add(inv.getBalanceDue());
                }
            }
        }

        return new PatientHistorySummary(
                patient,
                appointments,
                invoices,
                ipdAdmissions,
                totalBilled,
                totalPaid,
                totalOutstanding
        );
    }

    public void setPatientActiveStatus(int patientId, boolean active) {
        User actor = requirePermissionIfAuthConfigured(Permission.MANAGE_PATIENT_STATUS);
        if (patientId <= 0) {
            throw new ValidationException("Patient ID must be positive.");
        }

        Patient existing = patientRepository.findById(patientId)
                .orElseThrow(() -> new ValidationException("Patient not found."));

        if (existing.isActive() == active) {
            throw new ValidationException(
                    "Patient account is already " + (active ? "active." : "inactive."));
        }

        if (!active) {
            if (patientRepository.hasActiveAdmissions(patientId)) {
                throw new ValidationException(
                        "Cannot deactivate patient with an active IPD admission.");
            }
            if (patientRepository.hasUnpaidInvoices(patientId)) {
                throw new ValidationException(
                        "Cannot deactivate patient with unpaid invoice balances.");
            }
        }

        boolean updated = patientRepository.updateActiveStatus(
                patientId, active, actor == null ? null : actor.getUserId());
        if (!updated) {
            throw new ValidationException("Failed to update patient account status.");
        }

        auditPatient(
                actor,
                active ? AuditAction.PATIENT_ACTIVATED : AuditAction.PATIENT_DEACTIVATED,
                patientId,
                "uhid=" + existing.getUhid()
        );
    }

    private void validateAndNormalizeDemographics(Patient patient, boolean isRegistration) {
        if (patient == null) {
            throw new ValidationException("Patient information cannot be null.");
        }
        if (patient.getFullName() == null || patient.getFullName().trim().isEmpty()) {
            throw new ValidationException("Patient full name is required.");
        }
        String cleanName = patient.getFullName().trim();
        if (cleanName.length() < 2 || cleanName.length() > 100) {
            throw new ValidationException("Patient full name must be between 2 and 100 characters.");
        }
        patient.setFullName(cleanName);

        // Primary mobile
        String cleanPhone = normalizeIndianPhone(patient.getPhone(), "Phone number is required.");
        patient.setPhone(cleanPhone);

        // Optional alternate phone
        if (patient.getAltPhone() != null && !patient.getAltPhone().trim().isEmpty()) {
            String cleanAlt = normalizeIndianPhone(patient.getAltPhone(), "Alternate phone is invalid.");
            if (cleanAlt.equals(cleanPhone)) {
                throw new ValidationException("Alternate phone must differ from primary mobile number.");
            }
            patient.setAltPhone(cleanAlt);
        } else {
            patient.setAltPhone(null);
        }

        // Optional email
        if (patient.getEmail() != null && !patient.getEmail().trim().isEmpty()) {
            String cleanEmail = patient.getEmail().trim().toLowerCase(Locale.ROOT);
            if (cleanEmail.length() > 120 || !cleanEmail.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
                throw new ValidationException("Invalid email address format.");
            }
            patient.setEmail(cleanEmail);
        } else {
            patient.setEmail(null);
        }

        // Date of birth & Age consistency
        if (patient.getDateOfBirth() != null) {
            LocalDate dob = patient.getDateOfBirth();
            LocalDate today = LocalDate.now();
            if (dob.isAfter(today)) {
                throw new ValidationException("Date of birth cannot be in the future.");
            }
            int computedAge = Period.between(dob, today).getYears();
            if (computedAge < 0 || computedAge > 125) {
                throw new ValidationException("Date of birth results in an invalid age (must be 0-125).");
            }
            if (isRegistration && patient.getAge() > 0 && Math.abs(patient.getAge() - computedAge) > 1) {
                throw new ValidationException(
                        "Provided age (" + patient.getAge() + ") does not match date of birth (computed age "
                                + computedAge + ").");
            }
            patient.setAge(computedAge);
        } else if (patient.getAge() < 0 || patient.getAge() > 125) {
            throw new ValidationException("Patient age must be between 0 and 125.");
        }

        if (patient.getGender() == null) {
            throw new ValidationException("Gender is required (MALE, FEMALE, or OTHER).");
        }

        // Optional blood group
        if (patient.getBloodGroup() != null && !patient.getBloodGroup().trim().isEmpty()) {
            String bg = patient.getBloodGroup().trim().toUpperCase(Locale.ROOT);
            if (!bg.matches("^(A|B|AB|O)[+-]$")) {
                throw new ValidationException("Invalid blood group. Expected A+, A-, B+, B-, AB+, AB-, O+, or O-.");
            }
            patient.setBloodGroup(bg);
        } else {
            patient.setBloodGroup(null);
        }

        // Optional PIN code (6 digits, cannot start with 0)
        if (patient.getPinCode() != null && !patient.getPinCode().trim().isEmpty()) {
            String pin = patient.getPinCode().trim();
            if (!pin.matches("^[1-9]\\d{5}$")) {
                throw new ValidationException("Invalid Indian PIN code. Must be 6 digits and not start with 0.");
            }
            patient.setPinCode(pin);
        } else {
            patient.setPinCode(null);
        }

        // Optional emergency contact phone
        if (patient.getEmergencyContactPhone() != null && !patient.getEmergencyContactPhone().trim().isEmpty()) {
            String ecPhone = normalizeIndianPhone(
                    patient.getEmergencyContactPhone(), "Emergency contact phone is invalid.");
            patient.setEmergencyContactPhone(ecPhone);
        } else {
            patient.setEmergencyContactPhone(null);
        }

        // Optional ABHA ID (14 digits)
        patient.setAbhaId(normalizeOptionalAbha(patient.getAbhaId()));
    }

    private String normalizeIndianPhone(String rawPhone, String requiredMessage) {
        if (rawPhone == null || rawPhone.trim().isEmpty()) {
            throw new ValidationException(requiredMessage);
        }
        String clean = rawPhone.trim().replaceAll("[\\s\\-\\+]", "");
        if (clean.startsWith("91") && clean.length() == 12) {
            clean = clean.substring(2);
        }
        if (!clean.matches("^[6-9]\\d{9}$")) {
            throw new ValidationException(
                    "Invalid Indian mobile number. Must be a 10-digit number starting with 6, 7, 8, or 9.");
        }
        return clean;
    }

    private String normalizeOptionalPhone(String rawPhone, boolean throwOnInvalid) {
        if (rawPhone == null || rawPhone.trim().isEmpty()) {
            return null;
        }
        try {
            return normalizeIndianPhone(rawPhone, "Phone is invalid.");
        } catch (ValidationException e) {
            if (throwOnInvalid) {
                throw e;
            }
            return rawPhone.trim();
        }
    }

    private String normalizeOptionalAbha(String rawAbha) {
        if (rawAbha == null || rawAbha.trim().isEmpty()) {
            return null;
        }
        String digitsOnly = rawAbha.trim().replaceAll("[\\s\\-]", "");
        if (!digitsOnly.matches("^\\d{14}$")) {
            throw new ValidationException(
                    "Invalid ABHA ID format. Must be a 14-digit number (e.g. 14-1234-5678-9012).");
        }
        return digitsOnly;
    }

    private User requirePermissionIfAuthConfigured(Permission permission) {
        if (authService == null) {
            return null;
        }
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }

    private void auditPatient(User actor, AuditAction action, int patientId, String details) {
        if (auditService == null || actor == null) {
            return;
        }
        try {
            auditService.record(actor, action, "PATIENT", String.valueOf(patientId), AuditOutcome.SUCCESS, details);
        } catch (RuntimeException e) {
            System.err.println("[SECURITY WARNING] Patient audit recording failed.");
        }
    }
}
