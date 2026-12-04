package com.hms.security;

import com.hms.model.Role;
import java.util.Arrays;
import java.util.Optional;

import static com.hms.security.Permission.*;

public enum MenuAction {

    REGISTER(
        1, "Register New Patient (UHID / ABHA / Referral)",
        REGISTER_PATIENT),

    SEARCH(
        2, "Search Patients (by UHID, Name, Phone, ABHA)",
        SEARCH_PATIENT),

    BOOK_OPD(
        3, "Book OPD Appointment (Doctor, Slot & Auto Token)",
        BOOK_APPOINTMENT),

    QUEUE(
        4, "View Today's Appointment Queue",
        VIEW_APPOINTMENT_QUEUE),

    UPDATE_STATUS(
        5, "Update Appointment Consultation Status",
        UPDATE_APPOINTMENT_STATUS),

    BILLING(
        6, "Create Invoice & Record Payment (PDF & UPI Receipt)",
        CREATE_INVOICE),

    ADMISSION(
        7, "IPD Bed Management & Inpatient Admission",
        IPD_ADMISSION),

    DISCHARGE(
        8, "IPD Patient Discharge & Bill Finalization",
        IPD_DISCHARGE),

    ANALYTICS(
        9, "Hospital Analytics & Revenue Overview",
        VIEW_ANALYTICS),

    EXPORT(
        10, "Export Patients to CSV",
        EXPORT_PATIENTS),

    ALERTS(
        11, "Run Pharmacy Expiry Check & Database Backup",
        PHARMACY_ALERTS),

    OUTSTANDING(
        12, "Record Outstanding Invoice Payment",
        COLLECT_OUTSTANDING_PAYMENT),

    INVOICE_LOOKUP(
        13, "Find Outstanding Bills / Reprint Invoice",
        VIEW_INVOICE),

    CATALOG(
        14, "View Pharmacy Catalog",
        VIEW_PHARMACY_CATALOG),

    CHANGE_MY_PASSWORD(
        15, "Change My Password",
        CHANGE_PASSWORD),

    MANAGE_STAFF(
        16, "Manage Staff",
        Permission.MANAGE_STAFF),

    VIEW_AUDIT_LOGS(
        17, "View Security Audit Logs",
        Permission.VIEW_AUDIT_LOGS),

    PATIENT_MANAGEMENT(
        18, "Patient Management (Profile, Update, History & Status)",
        Permission.VIEW_PATIENT_PROFILE),

    DOCTOR_MANAGEMENT(
        19, "Doctor & Department Management",
        Permission.MANAGE_DOCTORS),

    DOCTOR_DASHBOARD(
        20, "My Doctor Dashboard",
        Permission.VIEW_DOCTOR_DASHBOARD),

    BILLING_MANAGEMENT(
        21, "Billing & Payment Management",
        Permission.CREATE_INVOICE),

    FINANCIAL_APPROVALS(
        22, "Refunds, Discounts & Approvals",
        Permission.REQUEST_FINANCIAL_ADJUSTMENT),

    PHARMACY_MANAGEMENT(
        23, "Pharmacy & Inventory Management",
        Permission.VIEW_PHARMACY_CATALOG),

    IPD_MANAGEMENT(
        24, "IPD, Ward & Bed Management",
        Permission.VIEW_INPATIENT),

    CLINICAL_RECORDS(
        25, "Clinical Records & Prescriptions",
        Permission.VIEW_CLINICAL_RECORDS),

    LABORATORY_MANAGEMENT(
        26, "Laboratory & Diagnostic Management",
        Permission.VIEW_LAB_OPERATIONS),

    OWNER_DASHBOARD(
        27, "Hospital Owner Dashboard & Analytics",
        Permission.VIEW_EXECUTIVE_DASHBOARD),

    EXPENSE_BUDGET_MANAGEMENT(
        28, "Expense & Budget Management",
        Permission.CREATE_EXPENSE);

    private final int option;
    private final String label;
    private final Permission permission;

    MenuAction(
            int option,
            String label,
            Permission permission) {

        this.option = option;
        this.label = label;
        this.permission = permission;
    }

    public int getOption() {
        return option;
    }

    public String getLabel(Role role) {

        if (this == ALERTS &&
                !RolePermissionPolicy.hasPermission(
                        role, DATABASE_BACKUP)) {

            return "Run Pharmacy Expiry & Stock Check";
        }

        if (this == BILLING &&
                !RolePermissionPolicy.hasPermission(
                        role, NON_PHARMACY_BILLING)) {

            return "Create Pharmacy Invoice & Record Payment";
        }

        return label;
    }

    public Permission getPermission() {
        return permission;
    }

    public boolean isAllowed(Role role) {

        return RolePermissionPolicy.hasPermission(
                role, permission
        );
    }

    public static Optional<MenuAction> fromChoice(
            String choice) {

        return Arrays.stream(values())
                .filter(action ->
                        String.valueOf(action.option)
                                .equals(choice))
                .findFirst();
    }
}
