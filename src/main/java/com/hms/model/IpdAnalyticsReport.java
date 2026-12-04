package com.hms.model;

import java.math.BigDecimal;
import java.util.Map;

public record IpdAnalyticsReport(
        int operationalBeds,
        int occupiedBeds,
        BigDecimal bedOccupancyRatePercent,
        long admissionsCount,
        long dischargesCount,
        BigDecimal averageLengthOfStayDays,
        BigDecimal bedTurnoverRate,
        BigDecimal accommodationRevenue,
        BigDecimal ipdBilledAmount,
        BigDecimal ipdCollectedAmount,
        BigDecimal ipdOutstandingBalance,
        Map<String, String> wardBreakdown
) {
}
