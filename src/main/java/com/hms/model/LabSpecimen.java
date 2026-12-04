package com.hms.model;

import java.time.OffsetDateTime;

public class LabSpecimen {
    private int specimenId;
    private int branchId = 1;
    private String specimenNo;
    private int orderId;
    private int patientId;
    private String specimenType;
    private OffsetDateTime collectedAt;
    private int collectedBy;
    private OffsetDateTime receivedAt;
    private Integer receivedBy;
    private String status = "COLLECTED"; // COLLECTED, RECEIVED, REJECTED
    private String rejectionReason;
    private Integer recollectionOfSpecimenId;

    public int getSpecimenId() { return specimenId; }
    public void setSpecimenId(int specimenId) { this.specimenId = specimenId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public String getSpecimenNo() { return specimenNo; }
    public void setSpecimenNo(String specimenNo) { this.specimenNo = specimenNo; }
    public int getOrderId() { return orderId; }
    public void setOrderId(int orderId) { this.orderId = orderId; }
    public int getPatientId() { return patientId; }
    public void setPatientId(int patientId) { this.patientId = patientId; }
    public String getSpecimenType() { return specimenType; }
    public void setSpecimenType(String specimenType) { this.specimenType = specimenType; }
    public OffsetDateTime getCollectedAt() { return collectedAt; }
    public void setCollectedAt(OffsetDateTime collectedAt) { this.collectedAt = collectedAt; }
    public int getCollectedBy() { return collectedBy; }
    public void setCollectedBy(int collectedBy) { this.collectedBy = collectedBy; }
    public OffsetDateTime getReceivedAt() { return receivedAt; }
    public void setReceivedAt(OffsetDateTime receivedAt) { this.receivedAt = receivedAt; }
    public Integer getReceivedBy() { return receivedBy; }
    public void setReceivedBy(Integer receivedBy) { this.receivedBy = receivedBy; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getRejectionReason() { return rejectionReason; }
    public void setRejectionReason(String rejectionReason) { this.rejectionReason = rejectionReason; }
    public Integer getRecollectionOfSpecimenId() { return recollectionOfSpecimenId; }
    public void setRecollectionOfSpecimenId(Integer recollectionOfSpecimenId) { this.recollectionOfSpecimenId = recollectionOfSpecimenId; }
}
