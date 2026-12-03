package com.hms.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * Aggregated read-only view of a patient's profile and hospital history.
 */
public record PatientHistorySummary(
        Patient patient,
        List<Appointment> appointments,
        List<Invoice> invoices,
        List<IpdAdmission> ipdAdmissions,
        BigDecimal totalBilled,
        BigDecimal totalPaid,
        BigDecimal totalOutstanding
) {
}
