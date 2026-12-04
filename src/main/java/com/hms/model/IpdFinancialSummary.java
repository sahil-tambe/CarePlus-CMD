package com.hms.model;

import java.math.BigDecimal;

public record IpdFinancialSummary(
        int admissionId,
        String admissionNo,
        BigDecimal accommodationCharges,
        BigDecimal doctorVisitCharges,
        BigDecimal nursingCharges,
        BigDecimal procedureCharges,
        BigDecimal labDiagnosticCharges,
        BigDecimal pharmacyCharges,
        BigDecimal otherCharges,
        BigDecimal grossCharges,
        BigDecimal approvedDiscounts,
        BigDecimal creditNotes,
        BigDecimal netCharges,
        BigDecimal advancePaymentsCollected,
        BigDecimal unallocatedAdvances,
        BigDecimal otherVerifiedPayments,
        BigDecimal approvedRefunds,
        BigDecimal outstandingBalance,
        BigDecimal excessAdvanceAmount
) {
}
