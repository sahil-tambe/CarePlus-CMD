package com.hms.model;

import java.math.BigDecimal;
import java.time.LocalDate;

public record OwnerDashboardSummary(
        LocalDate fromDate,
        LocalDate toDate,
        // Financial Metrics
        BigDecimal grossBilled,
        BigDecimal approvedDiscounts,
        BigDecimal creditNotes,
        BigDecimal waivedAmounts,
        BigDecimal adjustedBilled,
        BigDecimal grossCollections,
        BigDecimal verifiedRefunds,
        BigDecimal netCollections,
        BigDecimal outstandingPatientReceivables,
        BigDecimal operatingExpensesApproved,
        BigDecimal expensePaymentsMade,
        BigDecimal supplierOutstandingBalances,
        BigDecimal patientAdvanceBalancesHeld,
        // Operational Metrics
        long totalRegisteredPatients,
        long newPatientRegistrations,
        long opdAppointments,
        long completedAppointments,
        long cancelledAppointments,
        long activeDoctors,
        int availableBeds,
        int occupiedBeds,
        BigDecimal bedOccupancyRatePercent,
        long admissionsCount,
        long dischargesCount,
        long labOrdersCount,
        long releasedLabReportsCount,
        long pharmacySalesTransactions,
        int lowStockMedicinesCount,
        int nearExpiryBatchesCount
) {
}
