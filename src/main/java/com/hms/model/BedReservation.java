package com.hms.model;

import java.time.OffsetDateTime;

public class BedReservation {
    private int reservationId;
    private int branchId = 1;
    private int bedId;
    private int patientId;
    private Integer reservedBy;
    private OffsetDateTime reservedAt;
    private OffsetDateTime expiresAt;
    private String status = "ACTIVE";
    private String notes;

    public int getReservationId() { return reservationId; }
    public void setReservationId(int reservationId) { this.reservationId = reservationId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public int getBedId() { return bedId; }
    public void setBedId(int bedId) { this.bedId = bedId; }
    public int getPatientId() { return patientId; }
    public void setPatientId(int patientId) { this.patientId = patientId; }
    public Integer getReservedBy() { return reservedBy; }
    public void setReservedBy(Integer reservedBy) { this.reservedBy = reservedBy; }
    public OffsetDateTime getReservedAt() { return reservedAt; }
    public void setReservedAt(OffsetDateTime reservedAt) { this.reservedAt = reservedAt; }
    public OffsetDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(OffsetDateTime expiresAt) { this.expiresAt = expiresAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
}
