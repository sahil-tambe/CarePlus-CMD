package com.hms.security;

import com.hms.exception.ValidationException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PasswordPolicyTest {

    @Test
    void validPasswordAccepted() {

        assertDoesNotThrow(() ->
                PasswordPolicy.validate("BlueRiver!2026"));
    }

    @Test
    void shortPasswordRejected() {

        assertThrows(ValidationException.class,
                () -> PasswordPolicy.validate("abc123"));
    }

    @Test
    void emptyPasswordRejected() {

        assertThrows(ValidationException.class,
                () -> PasswordPolicy.validate(""));
    }

    @Test
    void nullPasswordRejected() {

        assertThrows(ValidationException.class,
                () -> PasswordPolicy.validate(null));
    }

    @Test
    void commonPasswordRejected() {

        assertThrows(ValidationException.class,
                () -> PasswordPolicy.validate("password1234"));
    }

    @Test
    void oversizedPasswordRejected() {

        assertThrows(ValidationException.class,
                () -> PasswordPolicy.validate("A".repeat(73)));
    }

    @Test
    void utf8ByteLimitEnforced() {

        assertThrows(ValidationException.class,
                () -> PasswordPolicy.validate("é".repeat(37)));
    }

    @Test
    void matchingConfirmationAccepted() {

        assertDoesNotThrow(() ->
                PasswordPolicy.validateConfirmation(
                        "BlueRiver!2026",
                        "BlueRiver!2026"));
    }

    @Test
    void mismatchedConfirmationRejected() {

        assertThrows(ValidationException.class,
                () -> PasswordPolicy.validateConfirmation(
                        "BlueRiver!2026",
                        "Different!2026"));
    }

    @Test
    void controlCharactersRejected() {

        assertThrows(ValidationException.class,
                () -> PasswordPolicy.validate(
                        "BlueRiver!2026\n"));
    }
}
