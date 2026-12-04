package com.hms.model;

import java.time.OffsetDateTime;

public class MedicalDischargeSummary {
    private int summaryId;
    private int branchId = 1;
    private String summaryNo;
    private int patientId;
    private int admissionId;
    private int treatingDoctorId;
    private int authoredBy;
    private int versionNo = 1;
    private String status = "DRAFT"; // DRAFT, FINALIZED, AMENDED
    private String recordedDiagnoses;
    private String treatmentSummary;
    private String proceduresPerformed;
    private String labFindings;
    private String conditionAtDischarge;
    private String dischargeMedications;
    private String followUpInstructions;
    private String warningSigns;
    private String amendmentReason;
    private Integer parentSummaryId;
    private OffsetDateTime finalizedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public int getSummaryId() { return summaryId; }
    public void setSummaryId(int summaryId) { this.summaryId = summaryId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public String getSummaryNo() { return summaryNo; }
    public void setSummaryNo(String summaryNo) { this.summaryNo = summaryNo; }
    public int getPatientId() { return patientId; }
    public void setPatientId(int patientId) { this.patientId = patientId; }
    public int getAdmissionId() { return admissionId; }
    public void setAdmissionId(int admissionId) { this.admissionId = admissionId; }
    public int getTreatingDoctorId() { return treatingDoctorId; }
    public void setTreatingDoctorId(int treatingDoctorId) { this.treatingDoctorId = treatingDoctorId; }
    public int getAuthoredBy() { return authoredBy; }
    public void setAuthoredBy(int authoredBy) { this.authoredBy = authoredBy; }
    public int getVersionNo() { return versionNo; }
    public void setVersionNo(int versionNo) { this.versionNo = versionNo; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getRecordedDiagnoses() { return recordedDiagnoses; }
    public void setRecordedDiagnoses(String recordedDiagnoses) { this.recordedDiagnoses = recordedDiagnoses; }
    public String getTreatmentSummary() { return treatmentSummary; }
    public void setTreatmentSummary(String treatmentSummary) { this.treatmentSummary = treatmentSummary; }
    public String getProceduresPerformed() { return proceduresPerformed; }
    public void setProceduresPerformed(String proceduresPerformed) { this.proceduresPerformed = proceduresPerformed; }
    public String getLabFindings() { return labFindings; }
    public void setLabFindings(String labFindings) { this.labFindings = labFindings; }
    public String getConditionAtDischarge() { return conditionAtDischarge; }
    public void setConditionAtDischarge(String conditionAtDischarge) { this.conditionAtDischarge = conditionAtDischarge; }
    public String getDischargeMedications() { return dischargeMedications; }
    public void setDischargeMedications(String dischargeMedications) { this.dischargeMedications = dischargeMedications; }
    public String getFollowUpInstructions() { return followUpInstructions; }
    public void setFollowUpInstructions(String followUpInstructions) { this.followUpInstructions = followUpInstructions; }
    public String getWarningSigns() { return warningSigns; }
    public void setWarningSigns(String warningSigns) { this.warningSigns = warningSigns; }
    public String getAmendmentReason() { return amendmentReason; }
    public void setAmendmentReason(String amendmentReason) { this.amendmentReason = amendmentReason; }
    public Integer getParentSummaryId() { return parentSummaryId; }
    public void setParentSummaryId(Integer parentSummaryId) { this.parentSummaryId = parentSummaryId; }
    public OffsetDateTime getFinalizedAt() { return finalizedAt; }
    public void setFinalizedAt(OffsetDateTime finalizedAt) { this.finalizedAt = finalizedAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
