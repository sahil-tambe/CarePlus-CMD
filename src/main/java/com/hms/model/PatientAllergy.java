package com.hms.model;

import java.time.OffsetDateTime;

public class PatientAllergy {
    private int allergyId;
    private int branchId = 1;
    private int patientId;
    private String recordStatus = "KNOWN_ALLERGY"; // KNOWN_ALLERGY, NO_KNOWN_ALLERGIES
    private String allergen;
    private String reactionDescription;
    private String severity;
    private String verificationStatus = "CLINICIAN_RECORDED";
    private int recordedBy;
    private OffsetDateTime recordedAt;
    private boolean active = true;
    private String correctionNotes;
    private OffsetDateTime updatedAt;

    public int getAllergyId() { return allergyId; }
    public void setAllergyId(int allergyId) { this.allergyId = allergyId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public int getPatientId() { return patientId; }
    public void setPatientId(int patientId) { this.patientId = patientId; }
    public String getRecordStatus() { return recordStatus; }
    public void setRecordStatus(String recordStatus) { this.recordStatus = recordStatus; }
    public String getAllergen() { return allergen; }
    public void setAllergen(String allergen) { this.allergen = allergen; }
    public String getReactionDescription() { return reactionDescription; }
    public void setReactionDescription(String reactionDescription) { this.reactionDescription = reactionDescription; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }
    public String getVerificationStatus() { return verificationStatus; }
    public void setVerificationStatus(String verificationStatus) { this.verificationStatus = verificationStatus; }
    public int getRecordedBy() { return recordedBy; }
    public void setRecordedBy(int recordedBy) { this.recordedBy = recordedBy; }
    public OffsetDateTime getRecordedAt() { return recordedAt; }
    public void setRecordedAt(OffsetDateTime recordedAt) { this.recordedAt = recordedAt; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public String getCorrectionNotes() { return correctionNotes; }
    public void setCorrectionNotes(String correctionNotes) { this.correctionNotes = correctionNotes; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
