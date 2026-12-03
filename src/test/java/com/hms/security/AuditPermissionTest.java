package com.hms.security;

import com.hms.model.Role;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AuditPermissionTest {

    @Test
    void adminCanViewAuditLogs() {

        assertTrue(RolePermissionPolicy.hasPermission(
                Role.ADMIN, Permission.VIEW_AUDIT_LOGS));
    }

    @Test
    void nonAdminRolesCannotViewAuditLogs() {

        for (Role role : Role.values()) {

            if (role != Role.ADMIN) {

                assertFalse(
                    RolePermissionPolicy.hasPermission(
                        role, Permission.VIEW_AUDIT_LOGS));
            }
        }
    }

    @Test
    void unauthenticatedAccessDenied() {

        assertFalse(RolePermissionPolicy.hasPermission(
                null, Permission.VIEW_AUDIT_LOGS));
    }

    @Test
    void auditMenuOptionRegistered() {

        MenuAction action = MenuAction.fromChoice("17")
                .orElseThrow();

        assertEquals(
                Permission.VIEW_AUDIT_LOGS,
                action.getPermission());
    }

    @Test
    void auditMenuVisibleOnlyToAdmin() {

        MenuAction action = MenuAction.fromChoice("17")
                .orElseThrow();

        for (Role role : Role.values()) {

            assertEquals(
                    role == Role.ADMIN,
                    action.isAllowed(role));
        }
    }
}
