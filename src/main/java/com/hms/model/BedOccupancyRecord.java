package com.hms.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public class BedOccupancyRecord {
    private int occupancyId;
    private int branchId = 1;
    private int admissionId;
    private Integer wardId;
    private Integer roomId;
    private int bedId;
    private BigDecimal dailyRateSnapshot = BigDecimal.ZERO;
    private OffsetDateTime startedAt;
    private OffsetDateTime endedAt;
    private String transferReason;
    private Integer movedBy;

    public int getOccupancyId() { return occupancyId; }
    public void setOccupancyId(int occupancyId) { this.occupancyId = occupancyId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public int getAdmissionId() { return admissionId; }
    public void setAdmissionId(int admissionId) { this.admissionId = admissionId; }
    public Integer getWardId() { return wardId; }
    public void setWardId(Integer wardId) { this.wardId = wardId; }
    public Integer getRoomId() { return roomId; }
    public void setRoomId(Integer roomId) { this.roomId = roomId; }
    public int getBedId() { return bedId; }
    public void setBedId(int bedId) { this.bedId = bedId; }
    public BigDecimal getDailyRateSnapshot() { return dailyRateSnapshot; }
    public void setDailyRateSnapshot(BigDecimal dailyRateSnapshot) { this.dailyRateSnapshot = dailyRateSnapshot; }
    public OffsetDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(OffsetDateTime startedAt) { this.startedAt = startedAt; }
    public OffsetDateTime getEndedAt() { return endedAt; }
    public void setEndedAt(OffsetDateTime endedAt) { this.endedAt = endedAt; }
    public String getTransferReason() { return transferReason; }
    public void setTransferReason(String transferReason) { this.transferReason = transferReason; }
    public Integer getMovedBy() { return movedBy; }
    public void setMovedBy(Integer movedBy) { this.movedBy = movedBy; }
}
