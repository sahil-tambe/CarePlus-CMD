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

        // Administrator: administrative, operational, financial, and catalog permissions ONLY.
        // Explicitly excluded from clinical prescribing, clinical note signing, lab result verification,
        // and unrestricted clinical record authoring.
        POLICY.put(
                Role.ADMIN,
                EnumSet.complementOf(EnumSet.of(
                        VIEW_CLINICAL_RECORDS,
                        MANAGE_ENCOUNTERS,
                        CREATE_CLINICAL_NOTES,
                        FINALIZE_CLINICAL_NOTES,
                        AMEND_CLINICAL_NOTES,
                        RECORD_ALLERGIES,
                        RECORD_VITALS,
                        CREATE_PRESCRIPTION,
                        FINALIZE_PRESCRIPTION,
                        AMEND_PRESCRIPTION,
                        ORDER_LAB_TEST,
                        COLLECT_SPECIMEN,
                        ENTER_LAB_RESULT,
                        VERIFY_LAB_RESULT,
                        RELEASE_LAB_REPORT,
                        CREATE_MEDICAL_DISCHARGE_SUMMARY,
                        FINALIZE_MEDICAL_DISCHARGE_SUMMARY,
                        MANAGE_CLINICAL_DOCUMENTS
                ))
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
                        REQUEST_FINANCIAL_ADJUSTMENT,
                        VIEW_INPATIENT,
                        RESERVE_BED,
                        TRANSFER_PATIENT,
                        COLLECT_IPD_ADVANCE,
                        PROCESS_ADMIN_DISCHARGE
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
                        VIEW_PHARMACY_CATALOG,
                        VIEW_INPATIENT,
                        AUTHORIZE_CLINICAL_DISCHARGE,
                        VIEW_CLINICAL_RECORDS,
                        MANAGE_ENCOUNTERS,
                        CREATE_CLINICAL_NOTES,
                        FINALIZE_CLINICAL_NOTES,
                        AMEND_CLINICAL_NOTES,
                        RECORD_ALLERGIES,
                        RECORD_VITALS,
                        CREATE_PRESCRIPTION,
                        FINALIZE_PRESCRIPTION,
                        AMEND_PRESCRIPTION,
                        VIEW_LAB_OPERATIONS,
                        ORDER_LAB_TEST,
                        CREATE_MEDICAL_DISCHARGE_SUMMARY,
                        FINALIZE_MEDICAL_DISCHARGE_SUMMARY,
                        MANAGE_CLINICAL_DOCUMENTS,
                        VIEW_CLINICAL_REPORTS
                )
        );

        // Nurse
        POLICY.put(
                Role.NURSE,
                EnumSet.of(
                        SEARCH_PATIENT,
                        VIEW_PATIENT_PROFILE,
                        VIEW_PATIENT_HISTORY,
                        VIEW_PHARMACY_CATALOG,
                        VIEW_INPATIENT,
                        VIEW_CLINICAL_RECORDS,
                        RECORD_ALLERGIES,
                        RECORD_VITALS,
                        VIEW_LAB_OPERATIONS,
                        COLLECT_SPECIMEN,
                        MANAGE_CLINICAL_DOCUMENTS,
                        CHANGE_PASSWORD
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
                        VIEW_PHARMACY_REPORTS,
                        VIEW_INPATIENT,
                        POST_IPD_CHARGES,
                        VIEW_CLINICAL_RECORDS,
                        DISPENSE_PRESCRIPTION
                )
        );

        // Lab Technician
        POLICY.put(
                Role.LAB_TECHNICIAN,
                EnumSet.of(
                        SEARCH_PATIENT,
                        VIEW_LAB_OPERATIONS,
                        MANAGE_LAB_CATALOG,
                        COLLECT_SPECIMEN,
                        ENTER_LAB_RESULT,
                        VIEW_CLINICAL_REPORTS,
                        CHANGE_PASSWORD
                )
        );

        // Lab Verifier
        POLICY.put(
                Role.LAB_VERIFIER,
                EnumSet.of(
                        SEARCH_PATIENT,
                        VIEW_CLINICAL_RECORDS,
                        VIEW_LAB_OPERATIONS,
                        VERIFY_LAB_RESULT,
                        RELEASE_LAB_REPORT,
                        VIEW_CLINICAL_REPORTS,
                        CHANGE_PASSWORD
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
                        VIEW_PHARMACY_REPORTS,
                        VIEW_INPATIENT,
                        POST_IPD_CHARGES,
                        COLLECT_IPD_ADVANCE,
                        VIEW_IPD_FINANCIALS,
                        PROCESS_ADMIN_DISCHARGE,
                        VIEW_IPD_REPORTS,
                        CREATE_EXPENSE,
                        RECORD_EXPENSE_PAYMENT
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
