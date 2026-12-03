package com.hms.security;

import com.hms.exception.ValidationException;
import com.hms.model.Role;

import java.util.Locale;

public final class StaffPolicy {

    private StaffPolicy() {
    }

    public static String validateUsername(String username) {

        if (username == null || username.isBlank()) {

            throw new ValidationException(
                    "Username is required."
            );
        }

        String normalized = username.trim()
                .toLowerCase(Locale.ROOT);

        if (!normalized.matches("[a-z0-9_]{4,30}")) {

            throw new ValidationException(
                    "Username must contain 4-30 characters. "
                    + "Only letters, numbers and underscores "
                    + "are allowed."
            );
        }

        return normalized;
    }

    public static String validateFullName(String fullName) {

        if (fullName == null || fullName.isBlank()) {

            throw new ValidationException(
                    "Employee full name is required."
            );
        }

        String normalized = fullName.trim()
                .replaceAll(" +", " ");

        if (normalized.length() < 2
                || normalized.length() > 100) {

            throw new ValidationException(
                    "Full name must contain 2-100 characters."
            );
        }

        if (!normalized.matches(
                "[\\p{L}\\p{M} .'’\\-]+")
                || normalized.codePoints()
                    .noneMatch(Character::isLetter)) {

            throw new ValidationException(
                    "Employee name contains invalid characters."
            );
        }

        return normalized;
    }

    public static Role validateRole(Role role) {

        if (role == null) {

            throw new ValidationException(
                    "Employee role is required."
            );
        }

        return role;
    }

    public static void validateUserId(int userId) {

        if (userId <= 0) {

            throw new ValidationException(
                    "Invalid employee ID."
            );
        }
    }

    public static void validateTemporaryPassword(
            String password,
            String confirmation) {

        PasswordPolicy.validateConfirmation(
                password, confirmation
        );
    }
}
