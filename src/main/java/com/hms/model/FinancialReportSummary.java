package com.hms.model;

import java.math.BigDecimal;
import java.util.Map;

public record FinancialReportSummary(
        BigDecimal grossBilled,
        BigDecimal totalDiscounts,
        BigDecimal totalWaived,
        BigDecimal totalCreditNotes,
        BigDecimal cancelledAmount,
        BigDecimal netBilled,
        BigDecimal totalCollected,
        BigDecimal totalRefunds,
        BigDecimal netCollections,
        BigDecimal totalOutstanding,
        Map<String, BigDecimal> collectionsByMethod,
        Map<String, BigDecimal> collectionsByCategory,
        Map<String, BigDecimal> collectionsByDepartment,
        Map<String, BigDecimal> refundsByMethod
) {
}
