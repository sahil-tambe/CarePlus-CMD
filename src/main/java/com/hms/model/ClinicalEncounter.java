package com.hms.model;

import java.time.OffsetDateTime;

public class ClinicalEncounter {
    private int encounterId;
    private int branchId = 1;
    private String encounterNo;
    private int patientId;
    private int doctorId;
    private Integer appointmentId;
    private Integer admissionId;
    private String encounterType; // OPD_CONSULTATION, IPD_CONSULTATION, FOLLOW_UP, EMERGENCY, SPECIALIST_REFERRAL
    private OffsetDateTime startedAt;
    private OffsetDateTime completedAt;
    private String status = "OPEN"; // OPEN, IN_PROGRESS, SIGNED, AMENDED, CLOSED
    private Integer responsibleUserId;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public int getEncounterId() { return encounterId; }
    public void setEncounterId(int encounterId) { this.encounterId = encounterId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public String getEncounterNo() { return encounterNo; }
    public void setEncounterNo(String encounterNo) { this.encounterNo = encounterNo; }
    public int getPatientId() { return patientId; }
    public void setPatientId(int patientId) { this.patientId = patientId; }
    public int getDoctorId() { return doctorId; }
    public void setDoctorId(int doctorId) { this.doctorId = doctorId; }
    public Integer getAppointmentId() { return appointmentId; }
    public void setAppointmentId(Integer appointmentId) { this.appointmentId = appointmentId; }
    public Integer getAdmissionId() { return admissionId; }
    public void setAdmissionId(Integer admissionId) { this.admissionId = admissionId; }
    public String getEncounterType() { return encounterType; }
    public void setEncounterType(String encounterType) { this.encounterType = encounterType; }
    public OffsetDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(OffsetDateTime startedAt) { this.startedAt = startedAt; }
    public OffsetDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(OffsetDateTime completedAt) { this.completedAt = completedAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getResponsibleUserId() { return responsibleUserId; }
    public void setResponsibleUserId(Integer responsibleUserId) { this.responsibleUserId = responsibleUserId; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
