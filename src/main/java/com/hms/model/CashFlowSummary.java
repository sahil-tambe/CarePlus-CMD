package com.hms.model;

import java.math.BigDecimal;
import java.time.LocalDate;

public record CashFlowSummary(
        LocalDate fromDate,
        LocalDate toDate,
        BigDecimal verifiedPatientCollections,
        BigDecimal cashCollections,
        BigDecimal digitalCollections,
        BigDecimal advancePaymentsReceived,
        BigDecimal verifiedRefunds,
        BigDecimal supplierPaymentsOutflow,
        BigDecimal operatingExpensePaymentsOutflow,
        BigDecimal netRecordedCashMovement
) {
}
