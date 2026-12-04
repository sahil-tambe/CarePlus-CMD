package com.hms.model;

import java.math.BigDecimal;

public record ClinicalOperationalSummary(
        long completedEncounters,
        long pendingClinicalNotes,
        long pendingLabOrders,
        long specimensAwaitingProcessing,
        long resultsAwaitingVerification,
        long releasedLabReports,
        BigDecimal averageLabTurnaroundHours,
        long pendingPrescriptions,
        long partiallyDispensedPrescriptions,
        long pendingMedicalDischargeSummaries
) {
}
