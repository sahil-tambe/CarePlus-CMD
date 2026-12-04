package com.hms.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public class IpdAdvance {
    private int advanceId;
    private int branchId = 1;
    private int admissionId;
    private int patientId;
    private String receiptNo;
    private BigDecimal amount = BigDecimal.ZERO;
    private PaymentMode paymentMode;
    private String referenceNo;
    private Integer collectedBy;
    private Integer shiftId;
    private Integer allocatedInvoiceId;
    private OffsetDateTime allocatedAt;
    private String status = "COLLECTED";
    private OffsetDateTime createdAt;

    public int getAdvanceId() { return advanceId; }
    public void setAdvanceId(int advanceId) { this.advanceId = advanceId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public int getAdmissionId() { return admissionId; }
    public void setAdmissionId(int admissionId) { this.admissionId = admissionId; }
    public int getPatientId() { return patientId; }
    public void setPatientId(int patientId) { this.patientId = patientId; }
    public String getReceiptNo() { return receiptNo; }
    public void setReceiptNo(String receiptNo) { this.receiptNo = receiptNo; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public PaymentMode getPaymentMode() { return paymentMode; }
    public void setPaymentMode(PaymentMode paymentMode) { this.paymentMode = paymentMode; }
    public String getReferenceNo() { return referenceNo; }
    public void setReferenceNo(String referenceNo) { this.referenceNo = referenceNo; }
    public Integer getCollectedBy() { return collectedBy; }
    public void setCollectedBy(Integer collectedBy) { this.collectedBy = collectedBy; }
    public Integer getShiftId() { return shiftId; }
    public void setShiftId(Integer shiftId) { this.shiftId = shiftId; }
    public Integer getAllocatedInvoiceId() { return allocatedInvoiceId; }
    public void setAllocatedInvoiceId(Integer allocatedInvoiceId) { this.allocatedInvoiceId = allocatedInvoiceId; }
    public OffsetDateTime getAllocatedAt() { return allocatedAt; }
    public void setAllocatedAt(OffsetDateTime allocatedAt) { this.allocatedAt = allocatedAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
