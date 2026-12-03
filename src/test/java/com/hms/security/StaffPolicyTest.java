package com.hms.security;

import com.hms.exception.ValidationException;
import com.hms.model.Role;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StaffPolicyTest {

    @Test
    void validUsernameAccepted() {
        assertEquals("reception_02",
                StaffPolicy.validateUsername("reception_02"));
    }

    @Test
    void usernameNormalized() {
        assertEquals("staff01",
                StaffPolicy.validateUsername(" Staff01 "));
    }

    @Test
    void shortUsernameRejected() {
        assertThrows(ValidationException.class,
                () -> StaffPolicy.validateUsername("abc"));
    }

    @Test
    void longUsernameRejected() {
        assertThrows(ValidationException.class,
                () -> StaffPolicy.validateUsername(
                        "a".repeat(31)));
    }

    @Test
    void invalidUsernameRejected() {
        assertThrows(ValidationException.class,
                () -> StaffPolicy.validateUsername("staff@01"));
    }

    @Test
    void emptyUsernameRejected() {
        assertThrows(ValidationException.class,
                () -> StaffPolicy.validateUsername(""));
    }

    @Test
    void validFullNameAccepted() {
        assertEquals("Rahul Sharma",
                StaffPolicy.validateFullName("Rahul Sharma"));
    }

    @Test
    void extraSpacesNormalized() {
        assertEquals("Rahul Sharma",
                StaffPolicy.validateFullName(" Rahul  Sharma "));
    }

    @Test
    void indianLanguageNameAccepted() {
        assertEquals("राहुल शर्मा",
                StaffPolicy.validateFullName("राहुल शर्मा"));
    }

    @Test
    void numericNameRejected() {
        assertThrows(ValidationException.class,
                () -> StaffPolicy.validateFullName("Rahul123"));
    }

    @Test
    void blankNameRejected() {
        assertThrows(ValidationException.class,
                () -> StaffPolicy.validateFullName(" "));
    }

    @Test
    void validRoleAccepted() {
        assertEquals(Role.RECEPTION,
                StaffPolicy.validateRole(Role.RECEPTION));
    }

    @Test
    void nullRoleRejected() {
        assertThrows(ValidationException.class,
                () -> StaffPolicy.validateRole(null));
    }

    @Test
    void validEmployeeIdAccepted() {
        assertDoesNotThrow(
                () -> StaffPolicy.validateUserId(1));
    }

    @Test
    void invalidEmployeeIdRejected() {
        assertThrows(ValidationException.class,
                () -> StaffPolicy.validateUserId(0));
    }

    @Test
    void weakTemporaryPasswordRejected() {
        assertThrows(ValidationException.class,
                () -> StaffPolicy.validateTemporaryPassword(
                        "admin123", "admin123"));
    }

    @Test
    void validTemporaryPasswordAccepted() {
        assertDoesNotThrow(
                () -> StaffPolicy.validateTemporaryPassword(
                        "BlueRiver!2026", "BlueRiver!2026"));
    }

    @Test
    void mismatchedPasswordRejected() {
        assertThrows(ValidationException.class,
                () -> StaffPolicy.validateTemporaryPassword(
                        "BlueRiver!2026", "Different!2026"));
    }
}
