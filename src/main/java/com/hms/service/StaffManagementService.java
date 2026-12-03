package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.AuditAction;
import com.hms.model.AuditOutcome;
import com.hms.model.Role;
import com.hms.model.User;
import com.hms.model.StaffSummary;
import com.hms.repository.AuditRepository;
import com.hms.repository.StaffRepository;
import com.hms.security.Permission;
import com.hms.security.StaffPolicy;

import org.mindrot.jbcrypt.BCrypt;

import java.util.List;
import java.util.Objects;

public class StaffManagementService {

    private final StaffRepository staffRepository;
    private final AuthService authService;
    private final AuditService auditService =
            new AuditService(new AuditRepository());

    public StaffManagementService(
            StaffRepository staffRepository,
            AuthService authService) {

        this.staffRepository =
                Objects.requireNonNull(staffRepository);

        this.authService =
                Objects.requireNonNull(authService);
    }

    // Verify administrator access
    private User requireAdmin() {

        authService.requireRole(Role.ADMIN);
        authService.requirePermission(Permission.MANAGE_STAFF);

        User admin = authService.getCurrentUser();

        StaffSummary freshAdmin = staffRepository
                .findById(
                        admin.getBranchId(),
                        admin.getUserId()
                )
                .orElseThrow(() -> new ValidationException(
                        "Administrator account not found."
                ));

        if (!freshAdmin.active()
                || freshAdmin.role() != Role.ADMIN
                || freshAdmin.mustChangePassword()) {

            throw new ValidationException(
                    "Administrator access denied."
            );
        }

        return admin;
    }

    // Register new employee
    public int registerStaff(
            String username,
            String fullName,
            Role role,
            String temporaryPassword,
            String confirmation) {

        User admin = requireAdmin();

        username = StaffPolicy.validateUsername(username);
        fullName = StaffPolicy.validateFullName(fullName);
        role = StaffPolicy.validateRole(role);

        StaffPolicy.validateTemporaryPassword(
                temporaryPassword, confirmation
        );

        if (role == Role.DOCTOR) {

            throw new ValidationException(
                    "Doctor registration requires "
                    + "doctor profile management."
            );
        }

        if (staffRepository.usernameExists(username)) {

            throw new ValidationException(
                    "Username already exists."
            );
        }

        String passwordHash = BCrypt.hashpw(
                temporaryPassword,
                BCrypt.gensalt(12)
        );

        int employeeId = staffRepository.createStaff(
                admin.getBranchId(),
                username,
                fullName,
                role,
                passwordHash
        );

        auditStaffOperation(
                admin,
                employeeId,
                AuditAction.STAFF_REGISTERED
        );

        return employeeId;
    }

    // View all employees
    public List<StaffSummary> getAllStaff() {

        User admin = requireAdmin();

        return staffRepository.findAll(
                admin.getBranchId()
        );
    }

    // Find employee by ID
    public StaffSummary getStaffById(int userId) {

        User admin = requireAdmin();

        StaffPolicy.validateUserId(userId);

        return staffRepository
                .findById(admin.getBranchId(), userId)
                .orElseThrow(() -> new ValidationException(
                        "Employee not found."
                ));
    }

    // Update employee details
    public void updateFullName(
            int userId,
            String fullName) {

        User admin = requireAdmin();

        StaffPolicy.validateUserId(userId);

        fullName = StaffPolicy.validateFullName(fullName);

        boolean updated = staffRepository.updateFullName(
                admin.getBranchId(),
                userId,
                fullName
        );

        if (!updated) {

            throw new ValidationException(
                    "Employee details could not be updated."
            );
        }

        auditStaffOperation(
                admin,
                userId,
                AuditAction.STAFF_DETAILS_UPDATED
        );
    }

    // Change employee role
    public void changeRole(
            int userId,
            Role newRole) {

        User admin = requireAdmin();

        StaffPolicy.validateUserId(userId);
        StaffPolicy.validateRole(newRole);

        boolean updated = staffRepository.updateRole(
                admin.getBranchId(),
                admin.getUserId(),
                userId,
                newRole
        );

        if (!updated) {

            throw new ValidationException(
                    "Employee role could not be updated."
            );
        }

        auditStaffOperation(
                admin,
                userId,
                AuditAction.STAFF_ROLE_CHANGED
        );
    }

    // Activate employee
    public void activateStaff(int userId) {

        updateStatus(userId, true);
    }

    // Deactivate employee
    public void deactivateStaff(int userId) {

        updateStatus(userId, false);
    }

    private void updateStatus(
            int userId,
            boolean active) {

        User admin = requireAdmin();

        StaffPolicy.validateUserId(userId);

        boolean updated =
                staffRepository.updateAccountStatus(
                        admin.getBranchId(),
                        admin.getUserId(),
                        userId,
                        active
                );

        if (!updated) {

            throw new ValidationException(
                    "Employee account status "
                    + "could not be updated."
            );
        }

        auditStaffOperation(
                admin,
                userId,
                active
                        ? AuditAction.STAFF_ACTIVATED
                        : AuditAction.STAFF_DEACTIVATED
        );
    }

    // Reset employee password
    public void resetStaffPassword(
            int userId,
            String temporaryPassword,
            String confirmation) {

        User admin = requireAdmin();

        StaffPolicy.validateUserId(userId);

        if (admin.getUserId() == userId) {

            throw new ValidationException(
                    "Use Change My Password "
                    + "to change your own password."
            );
        }

        StaffSummary employee =
                getStaffById(userId);

        if (!employee.active()) {

            throw new ValidationException(
                    "Employee account is inactive."
            );
        }

        if (employee.role() == Role.ADMIN) {

            throw new ValidationException(
                    "Administrator password recovery "
                    + "requires a separate secure process."
            );
        }

        StaffPolicy.validateTemporaryPassword(
                temporaryPassword,
                confirmation
        );

        String passwordHash = BCrypt.hashpw(
                temporaryPassword,
                BCrypt.gensalt(12)
        );

        boolean updated =
                staffRepository.resetPassword(
                        admin.getBranchId(),
                        userId,
                        passwordHash
                );

        if (!updated) {

            throw new ValidationException(
                    "Employee password could not be reset."
            );
        }

        auditStaffOperation(
                admin,
                userId,
                AuditAction.STAFF_PASSWORD_RESET
        );
    }

    private void auditStaffOperation(
            User admin,
            int targetUserId,
            AuditAction action) {

        try {

            auditService.record(
                    admin,
                    action,
                    "USER",
                    String.valueOf(targetUserId),
                    AuditOutcome.SUCCESS
            );

        } catch (RuntimeException e) {

            System.err.println(
                    "[SECURITY WARNING] Staff audit recording failed."
            );
        }
    }
}
