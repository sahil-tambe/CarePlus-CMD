package com.hms.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public class Bed {
    private int bedId;
    private int branchId = 1;
    private Integer wardId;
    private Integer roomId;
    private String wardName;
    private String bedNumber;
    private String bedCategory;
    private BigDecimal dailyRate = BigDecimal.ZERO;
    private String status = "AVAILABLE";
    private boolean active = true;
    private boolean cleaningRequired = true;
    private OffsetDateTime updatedAt;

    public int getBedId() { return bedId; }
    public void setBedId(int bedId) { this.bedId = bedId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public Integer getWardId() { return wardId; }
    public void setWardId(Integer wardId) { this.wardId = wardId; }
    public Integer getRoomId() { return roomId; }
    public void setRoomId(Integer roomId) { this.roomId = roomId; }
    public String getWardName() { return wardName; }
    public void setWardName(String wardName) { this.wardName = wardName; }
    public String getBedNumber() { return bedNumber; }
    public void setBedNumber(String bedNumber) { this.bedNumber = bedNumber; }
    public String getBedCategory() { return bedCategory; }
    public void setBedCategory(String bedCategory) { this.bedCategory = bedCategory; }
    public BigDecimal getDailyRate() { return dailyRate; }
    public void setDailyRate(BigDecimal dailyRate) { this.dailyRate = dailyRate; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public boolean isCleaningRequired() { return cleaningRequired; }
    public void setCleaningRequired(boolean cleaningRequired) { this.cleaningRequired = cleaningRequired; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
