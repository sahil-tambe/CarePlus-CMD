package com.hms.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public class CreditNote {
    private int creditNoteId;
    private int branchId = 1;
    private String creditNoteNo;
    private int invoiceId;
    private Integer approvalRequestId;
    private BigDecimal amount = BigDecimal.ZERO;
    private String reason;
    private int createdBy;
    private String status = "APPLIED";
    private OffsetDateTime createdAt;

    public int getCreditNoteId() { return creditNoteId; }
    public void setCreditNoteId(int creditNoteId) { this.creditNoteId = creditNoteId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public String getCreditNoteNo() { return creditNoteNo; }
    public void setCreditNoteNo(String creditNoteNo) { this.creditNoteNo = creditNoteNo; }
    public int getInvoiceId() { return invoiceId; }
    public void setInvoiceId(int invoiceId) { this.invoiceId = invoiceId; }
    public Integer getApprovalRequestId() { return approvalRequestId; }
    public void setApprovalRequestId(Integer approvalRequestId) { this.approvalRequestId = approvalRequestId; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public int getCreatedBy() { return createdBy; }
    public void setCreatedBy(int createdBy) { this.createdBy = createdBy; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
