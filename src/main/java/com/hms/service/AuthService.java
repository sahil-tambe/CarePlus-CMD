package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.config.DatabaseConfig;
import com.hms.model.Role;
import com.hms.model.User;
import com.hms.repository.UserRepository;
import com.hms.security.PasswordPolicy;
import com.hms.security.Permission;
import com.hms.security.RolePermissionPolicy;

import org.mindrot.jbcrypt.BCrypt;

import java.util.Arrays;

public class AuthService {

    private final UserRepository userRepository;
    private User currentUser;

    public AuthService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    // Authenticate employee
    public User login(String username, String plainPassword) {

        if (username == null || username.isBlank()
                || plainPassword == null
                || plainPassword.isBlank()) {

            throw new ValidationException(
                    "Username and password are required."
            );
        }

        User user = userRepository
                .findActiveByUsername(username.trim())
                .orElseThrow(() -> new ValidationException(
                        "Invalid username or password."
                ));

        // Verify encrypted password
        if (!BCrypt.checkpw(
                plainPassword, user.getPasswordHash())) {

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
                    "Demo password disabled. Set a unique password before using this account."
            );
        }

        this.currentUser = user;

        return user;
    }

    // Terminate current session
    public void logout() {
        this.currentUser = null;
    }

    // Retrieve authenticated employee
    public User getCurrentUser() {

        if (currentUser == null) {

            throw new ValidationException(
                    "No active user session. Please log in first."
            );
        }

        return currentUser;
    }

    // Existing role validation for backward compatibility
    public void requireRole(Role... allowedRoles) {

        User user = getCurrentUser();

        boolean permitted = Arrays.stream(allowedRoles)
                .anyMatch(r -> r == user.getRole());

        if (!permitted) {

            throw new ValidationException(
                    "Access denied for role "
                            + user.getRole() + "."
            );
        }
    }

    // NEW: Check centralized permission
    public boolean hasPermission(Permission permission) {

        if (currentUser == null) {
            return false;
        }

        return RolePermissionPolicy.hasPermission(
                currentUser.getRole(),
                permission
        );
    }

    // NEW: Enforce centralized permission
    public void requirePermission(Permission permission) {

        User user = getCurrentUser();

        if (!RolePermissionPolicy.hasPermission(
                user.getRole(), permission)) {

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
        logout();
    }
}
