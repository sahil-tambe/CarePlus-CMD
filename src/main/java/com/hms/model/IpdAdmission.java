package com.hms.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class IpdAdmission {
    private int admissionId;
    private String admissionNo;
    private int patientId;
    private int doctorId;
    private Integer treatingDoctorId;
    private Integer departmentId;
    private int bedId;
    private String admissionType = "PLANNED";
    private LocalDateTime admittedAt;
    private LocalDateTime dischargedAt;
    private String admissionNotes;
    private String admissionReason;
    private String referralSource;
    private String emergencyContact;
    private Integer estimatedStayDays;
    private BigDecimal rateSnapshot = BigDecimal.ZERO;
    private boolean emergencyExceptionFlag;
    private Integer createdBy;
    private LocalDateTime dischargeRequestedAt;
    private Integer dischargeRequestedBy;
    private LocalDateTime dischargeAuthorizedAt;
    private Integer dischargeAuthorizedBy;
    private Integer dischargedBy;
    private Integer finalInvoiceId;
    private String status = "ADMITTED";

    public int getAdmissionId() { return admissionId; }
    public void setAdmissionId(int admissionId) { this.admissionId = admissionId; }
    public String getAdmissionNo() { return admissionNo; }
    public void setAdmissionNo(String admissionNo) { this.admissionNo = admissionNo; }
    public int getPatientId() { return patientId; }
    public void setPatientId(int patientId) { this.patientId = patientId; }
    public int getDoctorId() { return doctorId; }
    public void setDoctorId(int doctorId) { this.doctorId = doctorId; }
    public Integer getTreatingDoctorId() { return treatingDoctorId; }
    public void setTreatingDoctorId(Integer treatingDoctorId) { this.treatingDoctorId = treatingDoctorId; }
    public Integer getDepartmentId() { return departmentId; }
    public void setDepartmentId(Integer departmentId) { this.departmentId = departmentId; }
    public int getBedId() { return bedId; }
    public void setBedId(int bedId) { this.bedId = bedId; }
    public String getAdmissionType() { return admissionType; }
    public void setAdmissionType(String admissionType) { this.admissionType = admissionType; }
    public LocalDateTime getAdmittedAt() { return admittedAt; }
    public void setAdmittedAt(LocalDateTime admittedAt) { this.admittedAt = admittedAt; }
    public LocalDateTime getDischargedAt() { return dischargedAt; }
    public void setDischargedAt(LocalDateTime dischargedAt) { this.dischargedAt = dischargedAt; }
    public String getAdmissionNotes() { return admissionNotes; }
    public void setAdmissionNotes(String admissionNotes) { this.admissionNotes = admissionNotes; }
    public String getAdmissionReason() { return admissionReason; }
    public void setAdmissionReason(String admissionReason) { this.admissionReason = admissionReason; }
    public String getReferralSource() { return referralSource; }
    public void setReferralSource(String referralSource) { this.referralSource = referralSource; }
    public String getEmergencyContact() { return emergencyContact; }
    public void setEmergencyContact(String emergencyContact) { this.emergencyContact = emergencyContact; }
    public Integer getEstimatedStayDays() { return estimatedStayDays; }
    public void setEstimatedStayDays(Integer estimatedStayDays) { this.estimatedStayDays = estimatedStayDays; }
    public BigDecimal getRateSnapshot() { return rateSnapshot; }
    public void setRateSnapshot(BigDecimal rateSnapshot) { this.rateSnapshot = rateSnapshot; }
    public boolean isEmergencyExceptionFlag() { return emergencyExceptionFlag; }
    public void setEmergencyExceptionFlag(boolean emergencyExceptionFlag) { this.emergencyExceptionFlag = emergencyExceptionFlag; }
    public Integer getCreatedBy() { return createdBy; }
    public void setCreatedBy(Integer createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getDischargeRequestedAt() { return dischargeRequestedAt; }
    public void setDischargeRequestedAt(LocalDateTime dischargeRequestedAt) { this.dischargeRequestedAt = dischargeRequestedAt; }
    public Integer getDischargeRequestedBy() { return dischargeRequestedBy; }
    public void setDischargeRequestedBy(Integer dischargeRequestedBy) { this.dischargeRequestedBy = dischargeRequestedBy; }
    public LocalDateTime getDischargeAuthorizedAt() { return dischargeAuthorizedAt; }
    public void setDischargeAuthorizedAt(LocalDateTime dischargeAuthorizedAt) { this.dischargeAuthorizedAt = dischargeAuthorizedAt; }
    public Integer getDischargeAuthorizedBy() { return dischargeAuthorizedBy; }
    public void setDischargeAuthorizedBy(Integer dischargeAuthorizedBy) { this.dischargeAuthorizedBy = dischargeAuthorizedBy; }
    public Integer getDischargedBy() { return dischargedBy; }
    public void setDischargedBy(Integer dischargedBy) { this.dischargedBy = dischargedBy; }
    public Integer getFinalInvoiceId() { return finalInvoiceId; }
    public void setFinalInvoiceId(Integer finalInvoiceId) { this.finalInvoiceId = finalInvoiceId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
