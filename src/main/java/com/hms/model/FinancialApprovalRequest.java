package com.hms.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public class FinancialApprovalRequest {
    private int requestId;
    private int branchId = 1;
    private ApprovalRequestType requestType;
    private int invoiceId;
    private Integer paymentId;
    private BigDecimal requestedAmount = BigDecimal.ZERO;
    private BigDecimal discountPercent;
    private BigDecimal targetSnapshotAmount = BigDecimal.ZERO;
    private String reason;
    private int requestedBy;
    private OffsetDateTime requestedAt;
    private Integer decidedBy;
    private OffsetDateTime decidedAt;
    private String decisionNotes;
    private Integer executedBy;
    private OffsetDateTime executedAt;
    private OffsetDateTime expiresAt;
    private ApprovalStatus status = ApprovalStatus.PENDING;
    private int version = 1;

    public int getRequestId() { return requestId; }
    public void setRequestId(int requestId) { this.requestId = requestId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public ApprovalRequestType getRequestType() { return requestType; }
    public void setRequestType(ApprovalRequestType requestType) { this.requestType = requestType; }
    public int getInvoiceId() { return invoiceId; }
    public void setInvoiceId(int invoiceId) { this.invoiceId = invoiceId; }
    public Integer getPaymentId() { return paymentId; }
    public void setPaymentId(Integer paymentId) { this.paymentId = paymentId; }
    public BigDecimal getRequestedAmount() { return requestedAmount; }
    public void setRequestedAmount(BigDecimal requestedAmount) { this.requestedAmount = requestedAmount; }
    public BigDecimal getDiscountPercent() { return discountPercent; }
    public void setDiscountPercent(BigDecimal discountPercent) { this.discountPercent = discountPercent; }
    public BigDecimal getTargetSnapshotAmount() { return targetSnapshotAmount; }
    public void setTargetSnapshotAmount(BigDecimal targetSnapshotAmount) { this.targetSnapshotAmount = targetSnapshotAmount; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public int getRequestedBy() { return requestedBy; }
    public void setRequestedBy(int requestedBy) { this.requestedBy = requestedBy; }
    public OffsetDateTime getRequestedAt() { return requestedAt; }
    public void setRequestedAt(OffsetDateTime requestedAt) { this.requestedAt = requestedAt; }
    public Integer getDecidedBy() { return decidedBy; }
    public void setDecidedBy(Integer decidedBy) { this.decidedBy = decidedBy; }
    public OffsetDateTime getDecidedAt() { return decidedAt; }
    public void setDecidedAt(OffsetDateTime decidedAt) { this.decidedAt = decidedAt; }
    public String getDecisionNotes() { return decisionNotes; }
    public void setDecisionNotes(String decisionNotes) { this.decisionNotes = decisionNotes; }
    public Integer getExecutedBy() { return executedBy; }
    public void setExecutedBy(Integer executedBy) { this.executedBy = executedBy; }
    public OffsetDateTime getExecutedAt() { return executedAt; }
    public void setExecutedAt(OffsetDateTime executedAt) { this.executedAt = executedAt; }
    public OffsetDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(OffsetDateTime expiresAt) { this.expiresAt = expiresAt; }
    public ApprovalStatus getStatus() { return status; }
    public void setStatus(ApprovalStatus status) { this.status = status; }
    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }
}
