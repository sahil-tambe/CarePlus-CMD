package com.hms.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public class Room {
    private int roomId;
    private int branchId = 1;
    private int wardId;
    private String roomNumber;
    private String roomCategory;
    private int capacity = 1;
    private BigDecimal standardCharge = BigDecimal.ZERO;
    private boolean active = true;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public int getRoomId() { return roomId; }
    public void setRoomId(int roomId) { this.roomId = roomId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public int getWardId() { return wardId; }
    public void setWardId(int wardId) { this.wardId = wardId; }
    public String getRoomNumber() { return roomNumber; }
    public void setRoomNumber(String roomNumber) { this.roomNumber = roomNumber; }
    public String getRoomCategory() { return roomCategory; }
    public void setRoomCategory(String roomCategory) { this.roomCategory = roomCategory; }
    public int getCapacity() { return capacity; }
    public void setCapacity(int capacity) { this.capacity = capacity; }
    public BigDecimal getStandardCharge() { return standardCharge; }
    public void setStandardCharge(BigDecimal standardCharge) { this.standardCharge = standardCharge; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
