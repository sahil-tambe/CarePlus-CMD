package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.Department;
import com.hms.model.Doctor;
import com.hms.model.User;
import com.hms.repository.AuditRepository;
import com.hms.repository.DepartmentRepository;
import com.hms.repository.DoctorRepository;
import com.hms.repository.StaffRepository;
import com.hms.security.Permission;
import com.hms.security.StaffPolicy;
import org.mindrot.jbcrypt.BCrypt;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class DoctorService {

    private static final Set<String> VALID_EMPLOYMENT_TYPES = Set.of("FULL_TIME", "VISITING", "CONSULTANT");

    private final DoctorRepository doctorRepository;
    private final DepartmentRepository departmentRepository;
    private final StaffRepository staffRepository;
    private final AuthService authService;
    private final AuditRepository auditRepository;

    public DoctorService(
            DoctorRepository doctorRepository,
            DepartmentRepository departmentRepository,
            StaffRepository staffRepository,
            AuthService authService,
            AuditRepository auditRepository) {
        this.doctorRepository = doctorRepository;
        this.departmentRepository = departmentRepository;
        this.staffRepository = staffRepository;
        this.authService = authService;
        this.auditRepository = auditRepository;
    }

    public Doctor registerDoctor(
            String username,
            String temporaryPassword,
            String confirmPassword,
            Doctor doctor) {
        User admin = requirePermissionIfConfigured(Permission.MANAGE_DOCTORS);
        int branchId = admin == null ? 1 : admin.getBranchId();

        String cleanUsername = StaffPolicy.validateUsername(username);
        StaffPolicy.validateTemporaryPassword(temporaryPassword, confirmPassword);
        if (staffRepository != null && staffRepository.usernameExists(cleanUsername)) {
            throw new ValidationException("Username already exists.");
        }

        validateDoctorFields(branchId, doctor, null);

        String passwordHash = BCrypt.hashpw(temporaryPassword, BCrypt.gensalt(12));
        return doctorRepository.registerDoctorAtomically(
                branchId, cleanUsername, passwordHash, doctor, admin, auditRepository);
    }

    public List<Doctor> getAllDoctors(boolean activeOnly) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_DOCTOR_AVAILABILITY);
        int branchId = actor == null ? 1 : actor.getBranchId();
        return activeOnly
                ? doctorRepository.findAllActive(branchId)
                : doctorRepository.findAll(branchId);
    }

    public List<Doctor> searchDoctors(String keyword) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_DOCTOR_AVAILABILITY);
        int branchId = actor == null ? 1 : actor.getBranchId();
        if (keyword == null || keyword.isBlank()) {
            return doctorRepository.findAll(branchId);
        }
        return doctorRepository.search(branchId, keyword);
    }

    public Doctor getDoctorById(int doctorId) {
        requirePermissionIfConfigured(Permission.VIEW_DOCTOR_AVAILABILITY);
        if (doctorId <= 0) {
            throw new ValidationException("Doctor ID must be positive.");
        }
        return doctorRepository.findById(doctorId)
                .orElseThrow(() -> new ValidationException("Doctor not found."));
    }

    public Doctor getDoctorForUser(int branchId, int userId) {
        return doctorRepository.findByUserId(branchId, userId)
                .orElseThrow(() -> new ValidationException("No doctor profile linked to this user account."));
    }

    public void updateDoctorProfile(Doctor updated, OffsetDateTime expectedUpdatedAt) {
        User admin = requirePermissionIfConfigured(Permission.MANAGE_DOCTORS);
        int branchId = admin == null ? 1 : admin.getBranchId();
        if (updated == null || updated.getDoctorId() <= 0) {
            throw new ValidationException("Valid doctor ID is required.");
        }
        Doctor existing = doctorRepository.findById(updated.getDoctorId())
                .orElseThrow(() -> new ValidationException("Doctor not found."));
        updated.setBranchId(branchId);
        updated.setUserId(existing.getUserId());

        validateDoctorFields(branchId, updated, updated.getDoctorId());

        OffsetDateTime lockTs = expectedUpdatedAt != null ? expectedUpdatedAt : existing.getUpdatedAt();
        if (!doctorRepository.updateProfile(updated, lockTs, admin, auditRepository)) {
            throw new ValidationException(
                    "Doctor profile was modified concurrently. Please reload and try again.");
        }
    }

    public void updateConsultationFee(int doctorId, BigDecimal newVisitFee, BigDecimal followupFee) {
        User admin = requirePermissionIfConfigured(Permission.MANAGE_DOCTORS);
        int branchId = admin == null ? 1 : admin.getBranchId();
        if (doctorId <= 0) {
            throw new ValidationException("Doctor ID must be positive.");
        }
        validateFee(newVisitFee, "New visit consultation fee");
        validateFee(followupFee, "Follow-up consultation fee");

        if (!doctorRepository.updateFees(branchId, doctorId, newVisitFee, followupFee, admin, auditRepository)) {
            throw new ValidationException("Doctor not found or fee could not be updated.");
        }
    }

    public void setDoctorActiveStatus(int doctorId, boolean active) {
        User admin = requirePermissionIfConfigured(Permission.MANAGE_DOCTORS);
        int branchId = admin == null ? 1 : admin.getBranchId();
        if (doctorId <= 0) {
            throw new ValidationException("Doctor ID must be positive.");
        }
        Doctor existing = doctorRepository.findById(doctorId)
                .orElseThrow(() -> new ValidationException("Doctor not found."));
        if (existing.isActive() == active) {
            throw new ValidationException("Doctor is already " + (active ? "active." : "inactive."));
        }
        if (!doctorRepository.setDoctorActiveStatus(branchId, doctorId, active, admin, auditRepository)) {
            throw new ValidationException("Doctor status could not be updated.");
        }
    }

    private void validateDoctorFields(int branchId, Doctor doctor, Integer excludeDoctorId) {
        if (doctor == null) {
            throw new ValidationException("Doctor details are required.");
        }
        doctor.setFullName(StaffPolicy.validateFullName(doctor.getFullName()));

        if (doctor.getSpecialization() == null || doctor.getSpecialization().trim().isEmpty()) {
            throw new ValidationException("Specialization is required.");
        }
        doctor.setSpecialization(doctor.getSpecialization().trim());

        if (doctor.getQualification() != null && !doctor.getQualification().trim().isEmpty()) {
            String q = doctor.getQualification().trim();
            if (q.length() > 100) {
                throw new ValidationException("Qualification must not exceed 100 characters.");
            }
            doctor.setQualification(q);
        } else {
            doctor.setQualification(null);
        }

        if (doctor.getDepartmentId() != null) {
            Department dept = departmentRepository.findById(branchId, doctor.getDepartmentId())
                    .orElseThrow(() -> new ValidationException("Selected department does not exist."));
            if (!dept.isActive()) {
                throw new ValidationException("Selected department is inactive.");
            }
        }

        if (doctor.getRegistrationNo() != null && !doctor.getRegistrationNo().trim().isEmpty()) {
            if (doctor.getRegistrationCouncil() == null || doctor.getRegistrationCouncil().trim().isEmpty()) {
                throw new ValidationException(
                        "Registration council/authority is required when medical registration number is provided.");
            }
            String regNo = doctor.getRegistrationNo().trim().toUpperCase(Locale.ROOT);
            String council = doctor.getRegistrationCouncil().trim();
            if (regNo.length() > 60 || council.length() > 100) {
                throw new ValidationException("Medical registration number or council exceeds maximum length.");
            }
            if (doctorRepository.existsMedicalRegistration(branchId, council, regNo, excludeDoctorId)) {
                throw new ValidationException(
                        "Duplicate medical registration number '" + regNo + "' under council '" + council + "'.");
            }
            doctor.setRegistrationNo(regNo);
            doctor.setRegistrationCouncil(council);
        } else {
            doctor.setRegistrationNo(null);
            doctor.setRegistrationCouncil(null);
        }

        if (doctor.getExperienceYears() < 0 || doctor.getExperienceYears() > 80) {
            throw new ValidationException("Experience years must be between 0 and 80.");
        }

        if (doctor.getContactPhone() != null && !doctor.getContactPhone().trim().isEmpty()) {
            String cleanPhone = doctor.getContactPhone().trim().replaceAll("[\\s\\-\\+]", "");
            if (cleanPhone.startsWith("91") && cleanPhone.length() == 12) {
                cleanPhone = cleanPhone.substring(2);
            }
            if (!cleanPhone.matches("^[6-9]\\d{9}$")) {
                throw new ValidationException("Doctor contact number must be a valid 10-digit Indian mobile number.");
            }
            doctor.setContactPhone(cleanPhone);
        } else {
            doctor.setContactPhone(null);
        }

        if (doctor.getEmail() != null && !doctor.getEmail().trim().isEmpty()) {
            String email = doctor.getEmail().trim().toLowerCase(Locale.ROOT);
            if (email.length() > 120 || !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
                throw new ValidationException("Invalid doctor email address.");
            }
            doctor.setEmail(email);
        } else {
            doctor.setEmail(null);
        }

        String empType = doctor.getEmploymentType() == null || doctor.getEmploymentType().isBlank()
                ? "FULL_TIME"
                : doctor.getEmploymentType().trim().toUpperCase(Locale.ROOT);
        if (!VALID_EMPLOYMENT_TYPES.contains(empType)) {
            throw new ValidationException("Employment type must be FULL_TIME, VISITING, or CONSULTANT.");
        }
        doctor.setEmploymentType(empType);

        validateFee(doctor.getNewVisitFee(), "New visit consultation fee");
        validateFee(doctor.getFollowupFee(), "Follow-up consultation fee");
    }

    private void validateFee(BigDecimal fee, String label) {
        if (fee == null || fee.compareTo(BigDecimal.ZERO) < 0) {
            throw new ValidationException(label + " must be zero or positive.");
        }
    }

    private User requirePermissionIfConfigured(Permission permission) {
        if (authService == null) {
            return null;
        }
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }
}
