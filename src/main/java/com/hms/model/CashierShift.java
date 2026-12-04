package com.hms.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public class CashierShift {
    private int shiftId;
    private int branchId = 1;
    private int cashierUserId;
    private OffsetDateTime openedAt;
    private BigDecimal openingCash = BigDecimal.ZERO;
    private OffsetDateTime closedAt;
    private BigDecimal expectedCash;
    private BigDecimal actualCash;
    private BigDecimal cashDifference;
    private BigDecimal cashRefunds = BigDecimal.ZERO;
    private BigDecimal totalRefunds = BigDecimal.ZERO;
    private String status = "OPEN";
    private Integer reviewedBy;
    private String notes;

    public int getShiftId() {
        return shiftId;
    }

    public void setShiftId(int shiftId) {
        this.shiftId = shiftId;
    }

    public int getBranchId() {
        return branchId;
    }

    public void setBranchId(int branchId) {
        this.branchId = branchId;
    }

    public int getCashierUserId() {
        return cashierUserId;
    }

    public void setCashierUserId(int cashierUserId) {
        this.cashierUserId = cashierUserId;
    }

    public OffsetDateTime getOpenedAt() {
        return openedAt;
    }

    public void setOpenedAt(OffsetDateTime openedAt) {
        this.openedAt = openedAt;
    }

    public BigDecimal getOpeningCash() {
        return openingCash;
    }

    public void setOpeningCash(BigDecimal openingCash) {
        this.openingCash = openingCash;
    }

    public OffsetDateTime getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(OffsetDateTime closedAt) {
        this.closedAt = closedAt;
    }

    public BigDecimal getExpectedCash() {
        return expectedCash;
    }

    public void setExpectedCash(BigDecimal expectedCash) {
        this.expectedCash = expectedCash;
    }

    public BigDecimal getActualCash() {
        return actualCash;
    }

    public void setActualCash(BigDecimal actualCash) {
        this.actualCash = actualCash;
    }

    public BigDecimal getCashDifference() {
        return cashDifference;
    }

    public void setCashDifference(BigDecimal cashDifference) {
        this.cashDifference = cashDifference;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getReviewedBy() {
        return reviewedBy;
    }

    public void setReviewedBy(Integer reviewedBy) {
        this.reviewedBy = reviewedBy;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public BigDecimal getCashRefunds() {
        return cashRefunds;
    }

    public void setCashRefunds(BigDecimal cashRefunds) {
        this.cashRefunds = cashRefunds == null ? BigDecimal.ZERO : cashRefunds;
    }

    public BigDecimal getTotalRefunds() {
        return totalRefunds;
    }

    public void setTotalRefunds(BigDecimal totalRefunds) {
        this.totalRefunds = totalRefunds == null ? BigDecimal.ZERO : totalRefunds;
    }
}
