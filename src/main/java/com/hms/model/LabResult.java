package com.hms.model;

import java.time.OffsetDateTime;

public class LabResult {
    private int resultId;
    private int branchId = 1;
    private int orderId;
    private int orderItemId;
    private int testId;
    private String resultValue;
    private String resultType = "NUMERIC"; // NUMERIC, QUALITATIVE, TEXT
    private String unit;
    private String applicableReferenceRange;
    private String rangeFlag;
    private String labComments;
    private String status = "DRAFT"; // DRAFT, VERIFIED, RELEASED, AMENDED
    private int versionNo = 1;
    private int enteredBy;
    private OffsetDateTime enteredAt;
    private Integer verifiedBy;
    private OffsetDateTime verifiedAt;
    private Integer releasedBy;
    private OffsetDateTime releasedAt;
    private String amendmentReason;
    private Integer parentResultId;

    public int getResultId() { return resultId; }
    public void setResultId(int resultId) { this.resultId = resultId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public int getOrderId() { return orderId; }
    public void setOrderId(int orderId) { this.orderId = orderId; }
    public int getOrderItemId() { return orderItemId; }
    public void setOrderItemId(int orderItemId) { this.orderItemId = orderItemId; }
    public int getTestId() { return testId; }
    public void setTestId(int testId) { this.testId = testId; }
    public String getResultValue() { return resultValue; }
    public void setResultValue(String resultValue) { this.resultValue = resultValue; }
    public String getResultType() { return resultType; }
    public void setResultType(String resultType) { this.resultType = resultType; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public String getApplicableReferenceRange() { return applicableReferenceRange; }
    public void setApplicableReferenceRange(String applicableReferenceRange) { this.applicableReferenceRange = applicableReferenceRange; }
    public String getRangeFlag() { return rangeFlag; }
    public void setRangeFlag(String rangeFlag) { this.rangeFlag = rangeFlag; }
    public String getLabComments() { return labComments; }
    public void setLabComments(String labComments) { this.labComments = labComments; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getVersionNo() { return versionNo; }
    public void setVersionNo(int versionNo) { this.versionNo = versionNo; }
    public int getEnteredBy() { return enteredBy; }
    public void setEnteredBy(int enteredBy) { this.enteredBy = enteredBy; }
    public OffsetDateTime getEnteredAt() { return enteredAt; }
    public void setEnteredAt(OffsetDateTime enteredAt) { this.enteredAt = enteredAt; }
    public Integer getVerifiedBy() { return verifiedBy; }
    public void setVerifiedBy(Integer verifiedBy) { this.verifiedBy = verifiedBy; }
    public OffsetDateTime getVerifiedAt() { return verifiedAt; }
    public void setVerifiedAt(OffsetDateTime verifiedAt) { this.verifiedAt = verifiedAt; }
    public Integer getReleasedBy() { return releasedBy; }
    public void setReleasedBy(Integer releasedBy) { this.releasedBy = releasedBy; }
    public OffsetDateTime getReleasedAt() { return releasedAt; }
    public void setReleasedAt(OffsetDateTime releasedAt) { this.releasedAt = releasedAt; }
    public String getAmendmentReason() { return amendmentReason; }
    public void setAmendmentReason(String amendmentReason) { this.amendmentReason = amendmentReason; }
    public Integer getParentResultId() { return parentResultId; }
    public void setParentResultId(Integer parentResultId) { this.parentResultId = parentResultId; }
}
