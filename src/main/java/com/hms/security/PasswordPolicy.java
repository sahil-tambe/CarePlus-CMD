package com.hms.security;

import com.hms.exception.ValidationException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

public final class PasswordPolicy {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_BYTES = 72;

    private static final Set<String> BLOCKED_PASSWORDS =
            Set.of(
                    "admin123",
                    "password123",
                    "password1234",
                    "123456789012",
                    "qwerty123456",
                    "administrator",
                    "careplus1234"
            );

    private PasswordPolicy() {
    }

    public static void validate(String password) {

        if (password == null || password.isBlank()) {

            throw new ValidationException(
                    "Password cannot be empty."
            );
        }

        if (password.codePointCount(
                0, password.length()) < MIN_LENGTH) {

            throw new ValidationException(
                    "Password must contain at least 12 characters."
            );
        }

        if (password.getBytes(
                StandardCharsets.UTF_8).length > MAX_BYTES) {

            throw new ValidationException(
                    "Password exceeds the BCrypt limit of 72 bytes."
            );
        }

        if (BLOCKED_PASSWORDS.contains(
                password.toLowerCase(Locale.ROOT))) {

            throw new ValidationException(
                    "This password is too common. Choose another."
            );
        }

        if (password.codePoints()
                .anyMatch(Character::isISOControl)) {

            throw new ValidationException(
                    "Password contains unsupported control characters."
            );
        }
    }

    public static void validateConfirmation(
            String password, String confirmation) {

        validate(password);

        if (!password.equals(confirmation)) {

            throw new ValidationException(
                    "New password and confirmation do not match."
            );
        }
    }
}
