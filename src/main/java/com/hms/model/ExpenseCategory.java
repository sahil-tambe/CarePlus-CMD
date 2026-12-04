package com.hms.model;

import java.time.OffsetDateTime;

public class ExpenseCategory {
    private int categoryId;
    private int branchId = 1;
    private String categoryCode;
    private String categoryName;
    private String accountingClass = "OPERATING";
    private String description;
    private boolean active = true;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public int getCategoryId() { return categoryId; }
    public void setCategoryId(int categoryId) { this.categoryId = categoryId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public String getCategoryCode() { return categoryCode; }
    public void setCategoryCode(String categoryCode) { this.categoryCode = categoryCode; }
    public String getCategoryName() { return categoryName; }
    public void setCategoryName(String categoryName) { this.categoryName = categoryName; }
    public String getAccountingClass() { return accountingClass; }
    public void setAccountingClass(String accountingClass) { this.accountingClass = accountingClass; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
