package com.hms.model;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ProfitabilitySummary(
        LocalDate fromDate,
        LocalDate toDate,
        BigDecimal adjustedBilledIncome,
        BigDecimal knownCostOfGoodsSold,
        boolean cogsIncomplete,
        BigDecimal recordedOperatingExpenses,
        BigDecimal estimatedOperatingSurplusOrDeficit,
        BigDecimal pharmacySalesRevenue,
        BigDecimal pharmacyGrossMargin,
        boolean pharmacyMarginIncomplete,
        String disclaimer
) {
}
