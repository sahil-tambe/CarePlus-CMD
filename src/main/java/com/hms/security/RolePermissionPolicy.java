package com.hms.security;

import com.hms.model.Role;
import java.util.EnumSet;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

import static com.hms.security.Permission.*;

public final class RolePermissionPolicy {

    private static final Map<Role, Set<Permission>> POLICY =
            new EnumMap<>(Role.class);

    static {

        // Administrator
        POLICY.put(
                Role.ADMIN,
                EnumSet.allOf(Permission.class)
        );

        // Receptionist
        POLICY.put(
                Role.RECEPTION,
                EnumSet.of(
                        REGISTER_PATIENT,
                        SEARCH_PATIENT,
                        BOOK_APPOINTMENT,
                        VIEW_APPOINTMENT_QUEUE,
                        UPDATE_APPOINTMENT_STATUS,
                        CREATE_INVOICE,
                        IPD_ADMISSION,
                        IPD_DISCHARGE,
                        COLLECT_OUTSTANDING_PAYMENT,
                        VIEW_INVOICE,
                        VIEW_PHARMACY_CATALOG,
                        NON_PHARMACY_BILLING,
                        VIEW_PATIENT_PROFILE,
                        VIEW_PATIENT_HISTORY,
                        UPDATE_PATIENT,
                        VIEW_DOCTOR_AVAILABILITY,
                        MANAGE_CASHIER_SHIFTS,
                        REQUEST_FINANCIAL_ADJUSTMENT
                )
        );

        // Doctor
        POLICY.put(
                Role.DOCTOR,
                EnumSet.of(
                        SEARCH_PATIENT,
                        VIEW_APPOINTMENT_QUEUE,
                        UPDATE_APPOINTMENT_STATUS,
                        IPD_ADMISSION,
                        VIEW_PATIENT_PROFILE,
                        VIEW_PATIENT_HISTORY,
                        VIEW_DOCTOR_AVAILABILITY,
                        VIEW_DOCTOR_DASHBOARD,
                        VIEW_PHARMACY_CATALOG
                )
        );

        // Pharmacist
        POLICY.put(
                Role.PHARMACIST,
                EnumSet.of(
                        CREATE_INVOICE,
                        VIEW_INVOICE,
                        PHARMACY_ALERTS,
                        VIEW_PHARMACY_CATALOG,
                        MANAGE_MEDICINE_CATALOG,
                        MANAGE_SUPPLIERS,
                        CREATE_PURCHASE_ORDER,
                        RECEIVE_GOODS,
                        DISPENSE_MEDICINE,
                        REQUEST_STOCK_ADJUSTMENT,
                        PROCESS_MEDICINE_RETURN,
                        PROCESS_SUPPLIER_RETURN,
                        VIEW_PHARMACY_REPORTS
                )
        );

        // Billing staff
        POLICY.put(
                Role.BILLING,
                EnumSet.of(
                        SEARCH_PATIENT,
                        CREATE_INVOICE,
                        IPD_DISCHARGE,
                        VIEW_ANALYTICS,
                        COLLECT_OUTSTANDING_PAYMENT,
                        VIEW_INVOICE,
                        VIEW_PHARMACY_CATALOG,
                        NON_PHARMACY_BILLING,
                        VIEW_PATIENT_PROFILE,
                        VIEW_PATIENT_HISTORY,
                        MANAGE_CASHIER_SHIFTS,
                        VIEW_FINANCIAL_REPORTS,
                        REQUEST_FINANCIAL_ADJUSTMENT,
                        EXECUTE_FINANCIAL_ADJUSTMENT,
                        VIEW_PHARMACY_REPORTS
                )
        );
    }

    // Allow every existing staff role to change its own password
    static {

        POLICY.values().forEach(
                permissions -> permissions.add(CHANGE_PASSWORD)
        );
    }

    private RolePermissionPolicy() {
    }

    public static boolean hasPermission(
            Role role, Permission permission) {

        if (role == null || permission == null) {
            return false;
        }

        return POLICY
                .getOrDefault(role, Set.of())
                .contains(permission);
    }

    public static Set<Permission> getPermissions(Role role) {

        if (role == null) {
            return Set.of();
        }

        return Set.copyOf(
                POLICY.getOrDefault(role, Set.of())
        );
    }
}
