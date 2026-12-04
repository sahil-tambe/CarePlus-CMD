package com.hms.model;

import java.math.BigDecimal;
import java.util.List;

public record ReconciliationReport(
        BigDecimal totalInvoiceNetExpected,
        BigDecimal totalPaymentsRecorded,
        BigDecimal totalOutstandingCalculated,
        BigDecimal totalOutstandingFromInvoices,
        BigDecimal totalIpdAdvancesCollected,
        BigDecimal totalIpdAdvancesAllocated,
        BigDecimal totalSupplierInvoiced,
        BigDecimal totalSupplierPaidAndCredited,
        BigDecimal totalSupplierOutstanding,
        BigDecimal totalExpenseObligations,
        BigDecimal totalExpensePaid,
        int inventoryBatchMismatches,
        List<String> discrepancies
) {
}
