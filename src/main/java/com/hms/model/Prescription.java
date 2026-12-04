package com.hms.model;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

public class Prescription {
    private int prescriptionId;
    private int branchId = 1;
    private String prescriptionNo;
    private int patientId;
    private int prescribingDoctorId;
    private int prescribedByUserId;
    private Integer encounterId;
    private Integer appointmentId;
    private Integer admissionId;
    private String status = "DRAFT"; // DRAFT, FINALIZED, PARTIALLY_DISPENSED, DISPENSED, CANCELLED, AMENDED
    private int versionNo = 1;
    private String clinicianInstructions;
    private String followUpInstructions;
    private String cancellationReason;
    private OffsetDateTime finalizedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private List<PrescriptionItem> items = new ArrayList<>();

    public int getPrescriptionId() { return prescriptionId; }
    public void setPrescriptionId(int prescriptionId) { this.prescriptionId = prescriptionId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public String getPrescriptionNo() { return prescriptionNo; }
    public void setPrescriptionNo(String prescriptionNo) { this.prescriptionNo = prescriptionNo; }
    public int getPatientId() { return patientId; }
    public void setPatientId(int patientId) { this.patientId = patientId; }
    public int getPrescribingDoctorId() { return prescribingDoctorId; }
    public void setPrescribingDoctorId(int prescribingDoctorId) { this.prescribingDoctorId = prescribingDoctorId; }
    public int getPrescribedByUserId() { return prescribedByUserId; }
    public void setPrescribedByUserId(int prescribedByUserId) { this.prescribedByUserId = prescribedByUserId; }
    public Integer getEncounterId() { return encounterId; }
    public void setEncounterId(Integer encounterId) { this.encounterId = encounterId; }
    public Integer getAppointmentId() { return appointmentId; }
    public void setAppointmentId(Integer appointmentId) { this.appointmentId = appointmentId; }
    public Integer getAdmissionId() { return admissionId; }
    public void setAdmissionId(Integer admissionId) { this.admissionId = admissionId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getVersionNo() { return versionNo; }
    public void setVersionNo(int versionNo) { this.versionNo = versionNo; }
    public String getClinicianInstructions() { return clinicianInstructions; }
    public void setClinicianInstructions(String clinicianInstructions) { this.clinicianInstructions = clinicianInstructions; }
    public String getFollowUpInstructions() { return followUpInstructions; }
    public void setFollowUpInstructions(String followUpInstructions) { this.followUpInstructions = followUpInstructions; }
    public String getCancellationReason() { return cancellationReason; }
    public void setCancellationReason(String cancellationReason) { this.cancellationReason = cancellationReason; }
    public OffsetDateTime getFinalizedAt() { return finalizedAt; }
    public void setFinalizedAt(OffsetDateTime finalizedAt) { this.finalizedAt = finalizedAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public List<PrescriptionItem> getItems() { return items; }
    public void setItems(List<PrescriptionItem> items) { this.items = items; }
}
