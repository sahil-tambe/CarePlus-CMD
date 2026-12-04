package com.hms.model;

import java.math.BigDecimal;

public record PharmacyFinancialReport(
        BigDecimal inventoryPurchaseCostValuation,
        boolean costValuationIncomplete,
        BigDecimal retailStockValue,
        BigDecimal totalPurchases,
        BigDecimal supplierOutstanding,
        BigDecimal pharmacySalesRevenue,
        BigDecimal pharmacyPaymentCollections,
        BigDecimal pharmacyRefunds,
        BigDecimal knownCostOfGoodsSold,
        BigDecimal estimatedGrossMargin,
        boolean marginIncomplete
) {
}
