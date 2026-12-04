package com.hms.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public class RefundRecord {
    private int refundId;
    private int branchId = 1;
    private int invoiceId;
    private int paymentId;
    private Integer approvalRequestId;
    private String refundNo;
    private BigDecimal refundAmount = BigDecimal.ZERO;
    private PaymentMode refundMode;
    private String reason;
    private String externalReference;
    private String verificationStatus = "MANUALLY_VERIFIED";
    private int requestedBy;
    private Integer approvedBy;
    private int executedBy;
    private Integer shiftId;
    private OffsetDateTime createdAt;

    public int getRefundId() { return refundId; }
    public void setRefundId(int refundId) { this.refundId = refundId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public int getInvoiceId() { return invoiceId; }
    public void setInvoiceId(int invoiceId) { this.invoiceId = invoiceId; }
    public int getPaymentId() { return paymentId; }
    public void setPaymentId(int paymentId) { this.paymentId = paymentId; }
    public Integer getApprovalRequestId() { return approvalRequestId; }
    public void setApprovalRequestId(Integer approvalRequestId) { this.approvalRequestId = approvalRequestId; }
    public String getRefundNo() { return refundNo; }
    public void setRefundNo(String refundNo) { this.refundNo = refundNo; }
    public BigDecimal getRefundAmount() { return refundAmount; }
    public void setRefundAmount(BigDecimal refundAmount) { this.refundAmount = refundAmount; }
    public PaymentMode getRefundMode() { return refundMode; }
    public void setRefundMode(PaymentMode refundMode) { this.refundMode = refundMode; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getExternalReference() { return externalReference; }
    public void setExternalReference(String externalReference) { this.externalReference = externalReference; }
    public String getVerificationStatus() { return verificationStatus; }
    public void setVerificationStatus(String verificationStatus) { this.verificationStatus = verificationStatus; }
    public int getRequestedBy() { return requestedBy; }
    public void setRequestedBy(int requestedBy) { this.requestedBy = requestedBy; }
    public Integer getApprovedBy() { return approvedBy; }
    public void setApprovedBy(Integer approvedBy) { this.approvedBy = approvedBy; }
    public int getExecutedBy() { return executedBy; }
    public void setExecutedBy(int executedBy) { this.executedBy = executedBy; }
    public Integer getShiftId() { return shiftId; }
    public void setShiftId(Integer shiftId) { this.shiftId = shiftId; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
