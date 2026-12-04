package com.hms.model;

import java.time.OffsetDateTime;

public class VitalSign {
    private int vitalId;
    private int branchId = 1;
    private int patientId;
    private Integer encounterId;
    private Integer admissionId;
    private String observationType; // BP, PULSE, RESP_RATE, TEMP, SPO2, HEIGHT, WEIGHT, OTHER
    private String measurementValue;
    private String unit;
    private OffsetDateTime recordedAt;
    private int recordedBy;
    private boolean amended;
    private String amendmentReason;

    public int getVitalId() { return vitalId; }
    public void setVitalId(int vitalId) { this.vitalId = vitalId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public int getPatientId() { return patientId; }
    public void setPatientId(int patientId) { this.patientId = patientId; }
    public Integer getEncounterId() { return encounterId; }
    public void setEncounterId(Integer encounterId) { this.encounterId = encounterId; }
    public Integer getAdmissionId() { return admissionId; }
    public void setAdmissionId(Integer admissionId) { this.admissionId = admissionId; }
    public String getObservationType() { return observationType; }
    public void setObservationType(String observationType) { this.observationType = observationType; }
    public String getMeasurementValue() { return measurementValue; }
    public void setMeasurementValue(String measurementValue) { this.measurementValue = measurementValue; }
    public String getUnit() { return unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public OffsetDateTime getRecordedAt() { return recordedAt; }
    public void setRecordedAt(OffsetDateTime recordedAt) { this.recordedAt = recordedAt; }
    public int getRecordedBy() { return recordedBy; }
    public void setRecordedBy(int recordedBy) { this.recordedBy = recordedBy; }
    public boolean isAmended() { return amended; }
    public void setAmended(boolean amended) { this.amended = amended; }
    public String getAmendmentReason() { return amendmentReason; }
    public void setAmendmentReason(String amendmentReason) { this.amendmentReason = amendmentReason; }
}
