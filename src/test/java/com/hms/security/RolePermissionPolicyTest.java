package com.hms.security;

import com.hms.model.Role;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static com.hms.security.Permission.*;

class RolePermissionPolicyTest {

    private Set<Integer> visibleOptions(Role role) {
        return Arrays.stream(MenuAction.values())
                .filter(action -> action.isAllowed(role))
                .map(MenuAction::getOption)
                .collect(Collectors.toSet());
    }

    @Test
    void adminCanAccessAllOptions() {
        assertEquals(23, visibleOptions(Role.ADMIN).size());

        for (Permission permission : Permission.values()) {
            assertTrue(RolePermissionPolicy.hasPermission(
                    Role.ADMIN, permission));
        }
    }

    @Test
    void receptionistHasCorrectMenu() {
        assertEquals(
                Set.of(1, 2, 3, 4, 5, 6, 7, 8, 12, 13, 14, 15, 18, 21, 22, 23),
                visibleOptions(Role.RECEPTION)
        );
    }

    @Test
    void doctorHasCorrectMenu() {
        assertEquals(
                Set.of(2, 4, 5, 7, 14, 15, 18, 20, 23),
                visibleOptions(Role.DOCTOR)
        );
    }

    @Test
    void pharmacistHasCorrectMenu() {
        assertEquals(
                Set.of(6, 11, 13, 14, 15, 21, 23),
                visibleOptions(Role.PHARMACIST)
        );
    }

    @Test
    void billingStaffHasCorrectMenu() {
        assertEquals(
                Set.of(2, 6, 8, 9, 12, 13, 14, 15, 18, 21, 22, 23),
                visibleOptions(Role.BILLING)
        );
    }

    @Test
    void pharmacistCannotRunBackup() {
        assertFalse(RolePermissionPolicy.hasPermission(
                Role.PHARMACIST, DATABASE_BACKUP));
    }

    @Test
    void pharmacistCannotBillNonPharmacyItems() {
        assertFalse(RolePermissionPolicy.hasPermission(
                Role.PHARMACIST, NON_PHARMACY_BILLING));
    }

    @Test
    void receptionistCannotExportPatients() {
        assertFalse(RolePermissionPolicy.hasPermission(
                Role.RECEPTION, EXPORT_PATIENTS));
    }

    @Test
    void doctorCannotCreateInvoice() {
        assertFalse(RolePermissionPolicy.hasPermission(
                Role.DOCTOR, CREATE_INVOICE));
    }

    @Test
    void billingCannotRegisterPatient() {
        assertFalse(RolePermissionPolicy.hasPermission(
                Role.BILLING, REGISTER_PATIENT));
    }

    @Test
    void nullRoleIsDenied() {
        assertFalse(RolePermissionPolicy.hasPermission(
                null, CREATE_INVOICE));

        assertTrue(RolePermissionPolicy
                .getPermissions(null).isEmpty());
    }

    @Test
    void nullPermissionIsDenied() {
        assertFalse(RolePermissionPolicy.hasPermission(
                Role.ADMIN, null));
    }

    @Test
    void invalidMenuOptionIsRejected() {
        assertTrue(MenuAction.fromChoice("99").isEmpty());
        assertTrue(MenuAction.fromChoice("abc").isEmpty());
        assertTrue(MenuAction.fromChoice("").isEmpty());
    }

    @Test
    void hiddenDoctorBillingOptionIsDeniedByPolicy() {
        MenuAction action = MenuAction
                .fromChoice("6")
                .orElseThrow();

        assertFalse(action.isAllowed(Role.DOCTOR));
    }

    @Test
    void onlyAdminCanRunDatabaseBackup() {
        for (Role role : Role.values()) {
            assertEquals(
                    role == Role.ADMIN,
                    RolePermissionPolicy.hasPermission(
                            role, DATABASE_BACKUP)
            );
        }
    }

    @Test
    void permissionSetCannotBeModified() {
        Set<Permission> permissions =
                RolePermissionPolicy.getPermissions(Role.DOCTOR);

        assertThrows(
                UnsupportedOperationException.class,
                () -> permissions.add(DATABASE_BACKUP)
        );
    }

    @Test
    void pharmacistSeesRestrictedBillingLabel() {
        assertEquals(
                "Create Pharmacy Invoice & Record Payment",
                MenuAction.BILLING.getLabel(Role.PHARMACIST)
        );
    }

    @Test
    void pharmacistSeesRestrictedAlertsLabel() {
        assertEquals(
                "Run Pharmacy Expiry & Stock Check",
                MenuAction.ALERTS.getLabel(Role.PHARMACIST)
        );
    }

    @Test
    void allStaffCanChangeOwnPassword() {

        for (Role role : Role.values()) {

            assertTrue(
                    RolePermissionPolicy.hasPermission(
                            role, CHANGE_PASSWORD)
            );
        }
    }

    @Test
    void unauthenticatedUserCannotChangePassword() {

        assertFalse(
                RolePermissionPolicy.hasPermission(
                        null, CHANGE_PASSWORD)
        );
    }

    @Test
    void changePasswordMenuOptionIsRegistered() {

        MenuAction action = MenuAction
                .fromChoice("15")
                .orElseThrow();

        assertEquals(
                CHANGE_PASSWORD,
                action.getPermission()
        );
    }
}
