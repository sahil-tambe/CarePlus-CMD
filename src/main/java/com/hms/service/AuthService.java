package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.config.DatabaseConfig;
import com.hms.model.AuditAction;
import com.hms.model.AuditOutcome;
import com.hms.model.Role;
import com.hms.model.User;
import com.hms.repository.AuditRepository;
import com.hms.repository.LoginAttemptRepository;
import com.hms.repository.UserRepository;
import com.hms.security.LoginAttemptService;
import com.hms.security.PasswordPolicy;
import com.hms.security.Permission;
import com.hms.security.RolePermissionPolicy;

import org.mindrot.jbcrypt.BCrypt;

import java.util.Arrays;

public class AuthService {

    private final UserRepository userRepository;
    private User currentUser;
    private final LoginAttemptService loginAttemptService;
    private final AuditService auditService;

    public AuthService(UserRepository userRepository) {
        this(
                userRepository,
                new LoginAttemptService(new LoginAttemptRepository()),
                new AuditService(new AuditRepository())
        );
    }

    public AuthService(
            UserRepository userRepository,
            LoginAttemptService loginAttemptService,
            AuditService auditService) {
        this.userRepository = userRepository;
        this.loginAttemptService = loginAttemptService;
        this.auditService = auditService;
    }

    // Authenticate employee
    public User login(String username, String plainPassword) {

        // Clear any previous authentication session
        this.currentUser = null;

        // Validate login input
        if (username == null || username.isBlank()
                || plainPassword == null
                || plainPassword.isBlank()) {

            throw new ValidationException(
                    "Username and password are required."
            );
        }

        String cleanUsername = username.trim();

        // Check whether login is temporarily locked
        try {

            loginAttemptService.checkAllowed(cleanUsername);

        } catch (ValidationException e) {

            auditLogin(
                    null,
                    cleanUsername,
                    AuditAction.LOGIN_LOCKED,
                    AuditOutcome.DENIED
            );

            throw e;
        }

        // Retrieve active employee account
        User user = userRepository
                .findActiveByUsername(cleanUsername)
                .orElse(null);

        // Verify credentials
        if (user == null || !BCrypt.checkpw(
                plainPassword, user.getPasswordHash())) {

            loginAttemptService.recordFailure(cleanUsername);

            auditLogin(
                    user,
                    cleanUsername,
                    AuditAction.LOGIN,
                    AuditOutcome.FAILURE
            );

            if (loginAttemptService.isLocked(cleanUsername)) {

                auditLogin(
                        user,
                        cleanUsername,
                        AuditAction.LOGIN_LOCKED,
                        AuditOutcome.DENIED
                );
            }

            // Immediately notify when the limit is reached
            loginAttemptService.checkAllowed(cleanUsername);

            throw new ValidationException(
                    "Invalid username or password."
            );
        }

        // Validate hospital branch
        if (user.getBranchId() != 1) {

            throw new ValidationException(
                    "Only branch 1 is supported in this release."
            );
        }

        // Prevent demo passwords in production mode
        if (!Boolean.parseBoolean(
                DatabaseConfig.getProperty("clinic.demo"))
                && ("admin123".equals(plainPassword)
                || BCrypt.checkpw(
                        "admin123", user.getPasswordHash()))) {

            throw new ValidationException(
                    "Demo password disabled. "
                    + "Set a unique password before using this account."
            );
        }

        var updatedAt = userRepository.recordLastLoginAndReturnUpdatedAt(
                user.getBranchId(),
                user.getUserId(),
                user.getPasswordHash()
        );

        if (updatedAt.isEmpty()) {

            throw new ValidationException(
                    "Account information has changed. "
                    + "Please log in again."
            );
        }
        user.setUpdatedAt(updatedAt.get());

        // Reset failed attempts after successful authentication
        loginAttemptService.recordSuccess(cleanUsername);

        // Establish authenticated session
        this.currentUser = user;

        auditLogin(
                user,
                cleanUsername,
                AuditAction.LOGIN,
                AuditOutcome.SUCCESS
        );

        return user;
    }

    // Terminate current session
    public void logout() {

        User previousUser = this.currentUser;

        this.currentUser = null;

        auditUser(
                previousUser,
                AuditAction.LOGOUT,
                AuditOutcome.SUCCESS
        );
    }

    private User validateActiveSession() {

        if (currentUser == null) {

            throw new ValidationException(
                    "Please log in first."
            );
        }

        User freshUser = userRepository
                .findActiveByUsername(
                        currentUser.getUsername()
                )
                .orElse(null);

        if (freshUser == null
                || freshUser.getUserId()
                    != currentUser.getUserId()
                || freshUser.getBranchId()
                    != currentUser.getBranchId()
                || freshUser.getRole()
                    != currentUser.getRole()
                || freshUser.isMustChangePassword()
                    != currentUser.isMustChangePassword()
                || !java.util.Objects.equals(
                        freshUser.getPasswordHash(),
                        currentUser.getPasswordHash())
                || (currentUser.getUpdatedAt() != null
                        && !java.util.Objects.equals(
                                freshUser.getUpdatedAt(),
                                currentUser.getUpdatedAt()))) {

            auditUser(
                    currentUser,
                    AuditAction.SESSION_REVOKED,
                    AuditOutcome.SUCCESS
            );

            logout();

            throw new ValidationException(
                    "Your account access has changed. "
                    + "Please log in again."
            );
        }

        return freshUser;
    }

    // Retrieve authenticated employee
    public User getCurrentUser() {

        return validateActiveSession();
    }

    // Existing role validation for backward compatibility
    public void requireRole(Role... allowedRoles) {

        User user = getCurrentUser();

        if (user.isMustChangePassword()) {

            auditUser(
                    user,
                    AuditAction.ACCESS_DENIED,
                    AuditOutcome.DENIED,
                    "reason=PASSWORD_CHANGE_REQUIRED"
            );

            throw new ValidationException(
                    "You must change your temporary password first."
            );
        }

        boolean permitted = Arrays.stream(allowedRoles)
                .anyMatch(r -> r == user.getRole());

        if (!permitted) {

            auditUser(
                    user,
                    AuditAction.ACCESS_DENIED,
                    AuditOutcome.DENIED,
                    "requiredRoles=" + Arrays.toString(allowedRoles)
            );

            throw new ValidationException(
                    "Access denied for role "
                            + user.getRole() + "."
            );
        }
    }

    // NEW: Check centralized permission
    public boolean hasPermission(Permission permission) {

        if (currentUser == null || permission == null) {
            return false;
        }

        User user = validateActiveSession();

        if (user.isMustChangePassword()) {

            return permission
                    == Permission.CHANGE_PASSWORD;
        }

        return RolePermissionPolicy.hasPermission(
                user.getRole(),
                permission
        );
    }

    // NEW: Enforce centralized permission
    public void requirePermission(Permission permission) {

        User user = getCurrentUser();

        if (user.isMustChangePassword()
                && permission != Permission.CHANGE_PASSWORD) {

            auditUser(
                    user,
                    AuditAction.ACCESS_DENIED,
                    AuditOutcome.DENIED,
                    "permission=" + (permission == null ? "NONE" : permission.name())
                            + ";reason=PASSWORD_CHANGE_REQUIRED"
            );

            throw new ValidationException(
                    "You must change your temporary password first."
            );
        }

        if (!hasPermission(permission)) {

            auditUser(
                    user,
                    AuditAction.ACCESS_DENIED,
                    AuditOutcome.DENIED,
                    "permission=" + (permission == null ? "NONE" : permission.name())
            );

            throw new ValidationException(
                    "Access denied for role "
                            + user.getRole() + "."
            );
        }
    }

    public void changePassword(
            String currentPassword,
            String newPassword,
            String confirmPassword) {

        // Verify active login session
        User user = getCurrentUser();

        // Retrieve latest employee information
        User freshUser = userRepository
                .findActiveByUsername(user.getUsername())
                .orElseThrow(() -> new ValidationException(
                        "Employee account is no longer active."
                ));

        // Verify account identity
        if (freshUser.getUserId() != user.getUserId()
                || freshUser.getBranchId() != user.getBranchId()) {

            logout();

            throw new ValidationException(
                    "Session is invalid. Please log in again."
            );
        }

        // Verify current password
        if (currentPassword == null
                || !BCrypt.checkpw(
                        currentPassword,
                        freshUser.getPasswordHash())) {

            throw new ValidationException(
                    "Current password is incorrect."
            );
        }

        // Validate new password and confirmation
        PasswordPolicy.validateConfirmation(
                newPassword,
                confirmPassword
        );

        // Reject reuse of current password
        if (BCrypt.checkpw(
                newPassword,
                freshUser.getPasswordHash())) {

            throw new ValidationException(
                    "New password must be different from current password."
            );
        }

        // Generate secure BCrypt password hash
        String newHash = BCrypt.hashpw(
                newPassword,
                BCrypt.gensalt(12)
        );

        // Update database securely
        boolean updated = userRepository.updatePasswordHash(
                freshUser.getUserId(),
                freshUser.getBranchId(),
                freshUser.getPasswordHash(),
                newHash
        );

        if (!updated) {

            logout();

            throw new ValidationException(
                    "Password update failed. Please log in again."
            );
        }

        // End current session after successful password change
        auditUser(
                freshUser,
                AuditAction.PASSWORD_CHANGED,
                AuditOutcome.SUCCESS
        );

        logout();
    }

    private void auditLogin(
            User user,
            String username,
            AuditAction action,
            AuditOutcome outcome) {

        try {

            auditService.recordLogin(
                    user == null ? 1 : user.getBranchId(),
                    user == null ? null : user.getUserId(),
                    username,
                    action,
                    outcome
            );

        } catch (RuntimeException e) {

            System.err.println(
                    "[SECURITY WARNING] Login audit recording failed."
            );
        }
    }

    private void auditUser(
            User user,
            AuditAction action,
            AuditOutcome outcome) {

        auditUser(user, action, outcome, null);
    }

    private void auditUser(
            User user,
            AuditAction action,
            AuditOutcome outcome,
            String details) {

        if (user == null) {
            return;
        }

        try {

            auditService.record(
                    user,
                    action,
                    "USER",
                    String.valueOf(user.getUserId()),
                    outcome,
                    details
            );

        } catch (RuntimeException e) {

            System.err.println(
                    "[SECURITY WARNING] Audit recording failed."
            );
        }
    }
}
