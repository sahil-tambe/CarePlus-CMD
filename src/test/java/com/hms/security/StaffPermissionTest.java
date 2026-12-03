package com.hms.security;

import com.hms.model.Role;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StaffPermissionTest {

    @Test
    void adminCanManageStaff() {
        assertTrue(RolePermissionPolicy.hasPermission(
                Role.ADMIN, Permission.MANAGE_STAFF));
    }

    @Test
    void receptionistCannotManageStaff() {
        assertFalse(RolePermissionPolicy.hasPermission(
                Role.RECEPTION, Permission.MANAGE_STAFF));
    }

    @Test
    void doctorCannotManageStaff() {
        assertFalse(RolePermissionPolicy.hasPermission(
                Role.DOCTOR, Permission.MANAGE_STAFF));
    }

    @Test
    void pharmacistCannotManageStaff() {
        assertFalse(RolePermissionPolicy.hasPermission(
                Role.PHARMACIST, Permission.MANAGE_STAFF));
    }

    @Test
    void billingCannotManageStaff() {
        assertFalse(RolePermissionPolicy.hasPermission(
                Role.BILLING, Permission.MANAGE_STAFF));
    }

    @Test
    void unauthenticatedUserCannotManageStaff() {
        assertFalse(RolePermissionPolicy.hasPermission(
                null, Permission.MANAGE_STAFF));
    }

    @Test
    void staffMenuOptionIsRegistered() {
        MenuAction action = MenuAction.fromChoice("16")
                .orElseThrow();

        assertEquals(
                Permission.MANAGE_STAFF,
                action.getPermission());
    }

    @Test
    void staffMenuVisibleOnlyToAdmin() {

        MenuAction action = MenuAction.fromChoice("16")
                .orElseThrow();

        for (Role role : Role.values()) {
            assertEquals(
                    role == Role.ADMIN,
                    action.isAllowed(role));
        }
    }
}
