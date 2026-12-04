package com.hms.model;

import java.math.BigDecimal;
import java.util.Map;

public record IpdDashboardSummary(
        int totalOperationalBeds,
        int availableBeds,
        int occupiedBeds,
        int reservedBeds,
        int cleaningBeds,
        int maintenanceBeds,
        int currentInpatients,
        int admissionsToday,
        int dischargesToday,
        int transfersToday,
        int pendingDischarges,
        Map<String, String> wardOccupancySummary,
        BigDecimal totalIpdAdvancesHeld,
        BigDecimal totalIpdOutstanding
) {
}
