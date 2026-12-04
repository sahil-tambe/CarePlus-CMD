package com.hms.model;

import java.time.OffsetDateTime;

public class ClinicalNote {
    private int noteId;
    private int branchId = 1;
    private int encounterId;
    private int patientId;
    private int versionNo = 1;
    private String status = "DRAFT"; // DRAFT, SIGNED, AMENDED
    private String chiefComplaint;
    private String historyOfPresentIllness;
    private String pastMedicalHistory;
    private String surgicalHistory;
    private String familyHistory;
    private String socialHistory;
    private String examinationFindings;
    private String assessment;
    private String recordedDiagnosis;
    private String treatmentPlan;
    private String followUpInstructions;
    private String notesText;
    private String amendmentReason;
    private Integer parentNoteId;
    private int authoredBy;
    private Integer signedBy;
    private OffsetDateTime signedAt;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public int getNoteId() { return noteId; }
    public void setNoteId(int noteId) { this.noteId = noteId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public int getEncounterId() { return encounterId; }
    public void setEncounterId(int encounterId) { this.encounterId = encounterId; }
    public int getPatientId() { return patientId; }
    public void setPatientId(int patientId) { this.patientId = patientId; }
    public int getVersionNo() { return versionNo; }
    public void setVersionNo(int versionNo) { this.versionNo = versionNo; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getChiefComplaint() { return chiefComplaint; }
    public void setChiefComplaint(String chiefComplaint) { this.chiefComplaint = chiefComplaint; }
    public String getHistoryOfPresentIllness() { return historyOfPresentIllness; }
    public void setHistoryOfPresentIllness(String historyOfPresentIllness) { this.historyOfPresentIllness = historyOfPresentIllness; }
    public String getPastMedicalHistory() { return pastMedicalHistory; }
    public void setPastMedicalHistory(String pastMedicalHistory) { this.pastMedicalHistory = pastMedicalHistory; }
    public String getSurgicalHistory() { return surgicalHistory; }
    public void setSurgicalHistory(String surgicalHistory) { this.surgicalHistory = surgicalHistory; }
    public String getFamilyHistory() { return familyHistory; }
    public void setFamilyHistory(String familyHistory) { this.familyHistory = familyHistory; }
    public String getSocialHistory() { return socialHistory; }
    public void setSocialHistory(String socialHistory) { this.socialHistory = socialHistory; }
    public String getExaminationFindings() { return examinationFindings; }
    public void setExaminationFindings(String examinationFindings) { this.examinationFindings = examinationFindings; }
    public String getAssessment() { return assessment; }
    public void setAssessment(String assessment) { this.assessment = assessment; }
    public String getRecordedDiagnosis() { return recordedDiagnosis; }
    public void setRecordedDiagnosis(String recordedDiagnosis) { this.recordedDiagnosis = recordedDiagnosis; }
    public String getTreatmentPlan() { return treatmentPlan; }
    public void setTreatmentPlan(String treatmentPlan) { this.treatmentPlan = treatmentPlan; }
    public String getFollowUpInstructions() { return followUpInstructions; }
    public void setFollowUpInstructions(String followUpInstructions) { this.followUpInstructions = followUpInstructions; }
    public String getNotesText() { return notesText; }
    public void setNotesText(String notesText) { this.notesText = notesText; }
    public String getAmendmentReason() { return amendmentReason; }
    public void setAmendmentReason(String amendmentReason) { this.amendmentReason = amendmentReason; }
    public Integer getParentNoteId() { return parentNoteId; }
    public void setParentNoteId(Integer parentNoteId) { this.parentNoteId = parentNoteId; }
    public int getAuthoredBy() { return authoredBy; }
    public void setAuthoredBy(int authoredBy) { this.authoredBy = authoredBy; }
    public Integer getSignedBy() { return signedBy; }
    public void setSignedBy(Integer signedBy) { this.signedBy = signedBy; }
    public OffsetDateTime getSignedAt() { return signedAt; }
    public void setSignedAt(OffsetDateTime signedAt) { this.signedAt = signedAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
