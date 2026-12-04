package com.hms.model;

import java.time.OffsetDateTime;

public class StockAdjustment {
    private int adjustmentId;
    private int branchId = 1;
    private String adjustmentNo;
    private int medicineId;
    private int batchId;
    private int expectedQty;
    private int countedQty;
    private int differenceQty;
    private String reasonCode;
    private String reasonDetails;
    private String status = "PENDING";
    private int requestedBy;
    private Integer approvedBy;
    private Integer executedBy;
    private OffsetDateTime requestedAt;
    private OffsetDateTime decidedAt;
    private OffsetDateTime executedAt;

    public int getAdjustmentId() { return adjustmentId; }
    public void setAdjustmentId(int adjustmentId) { this.adjustmentId = adjustmentId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public String getAdjustmentNo() { return adjustmentNo; }
    public void setAdjustmentNo(String adjustmentNo) { this.adjustmentNo = adjustmentNo; }
    public int getMedicineId() { return medicineId; }
    public void setMedicineId(int medicineId) { this.medicineId = medicineId; }
    public int getBatchId() { return batchId; }
    public void setBatchId(int batchId) { this.batchId = batchId; }
    public int getExpectedQty() { return expectedQty; }
    public void setExpectedQty(int expectedQty) { this.expectedQty = expectedQty; }
    public int getCountedQty() { return countedQty; }
    public void setCountedQty(int countedQty) { this.countedQty = countedQty; }
    public int getDifferenceQty() { return differenceQty; }
    public void setDifferenceQty(int differenceQty) { this.differenceQty = differenceQty; }
    public String getReasonCode() { return reasonCode; }
    public void setReasonCode(String reasonCode) { this.reasonCode = reasonCode; }
    public String getReasonDetails() { return reasonDetails; }
    public void setReasonDetails(String reasonDetails) { this.reasonDetails = reasonDetails; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getRequestedBy() { return requestedBy; }
    public void setRequestedBy(int requestedBy) { this.requestedBy = requestedBy; }
    public Integer getApprovedBy() { return approvedBy; }
    public void setApprovedBy(Integer approvedBy) { this.approvedBy = approvedBy; }
    public Integer getExecutedBy() { return executedBy; }
    public void setExecutedBy(Integer executedBy) { this.executedBy = executedBy; }
    public OffsetDateTime getRequestedAt() { return requestedAt; }
    public void setRequestedAt(OffsetDateTime requestedAt) { this.requestedAt = requestedAt; }
    public OffsetDateTime getDecidedAt() { return decidedAt; }
    public void setDecidedAt(OffsetDateTime decidedAt) { this.decidedAt = decidedAt; }
    public OffsetDateTime getExecutedAt() { return executedAt; }
    public void setExecutedAt(OffsetDateTime executedAt) { this.executedAt = executedAt; }
}
