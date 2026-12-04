package com.hms.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public class HospitalBudget {
    private int budgetId;
    private int branchId = 1;
    private String financialPeriod;
    private Integer departmentId;
    private int categoryId;
    private BigDecimal plannedAmount = BigDecimal.ZERO;
    private BigDecimal approvedAmount = BigDecimal.ZERO;
    private int versionNo = 1;
    private boolean active = true;
    private int createdBy;
    private Integer approvedBy;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private BigDecimal actualExpense = BigDecimal.ZERO;

    public int getBudgetId() { return budgetId; }
    public void setBudgetId(int budgetId) { this.budgetId = budgetId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public String getFinancialPeriod() { return financialPeriod; }
    public void setFinancialPeriod(String financialPeriod) { this.financialPeriod = financialPeriod; }
    public Integer getDepartmentId() { return departmentId; }
    public void setDepartmentId(Integer departmentId) { this.departmentId = departmentId; }
    public int getCategoryId() { return categoryId; }
    public void setCategoryId(int categoryId) { this.categoryId = categoryId; }
    public BigDecimal getPlannedAmount() { return plannedAmount; }
    public void setPlannedAmount(BigDecimal plannedAmount) { this.plannedAmount = plannedAmount; }
    public BigDecimal getApprovedAmount() { return approvedAmount; }
    public void setApprovedAmount(BigDecimal approvedAmount) { this.approvedAmount = approvedAmount; }
    public int getVersionNo() { return versionNo; }
    public void setVersionNo(int versionNo) { this.versionNo = versionNo; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public int getCreatedBy() { return createdBy; }
    public void setCreatedBy(int createdBy) { this.createdBy = createdBy; }
    public Integer getApprovedBy() { return approvedBy; }
    public void setApprovedBy(Integer approvedBy) { this.approvedBy = approvedBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public BigDecimal getActualExpense() { return actualExpense; }
    public void setActualExpense(BigDecimal actualExpense) { this.actualExpense = actualExpense; }
    public BigDecimal getRemainingBudget() { return approvedAmount.subtract(actualExpense); }
}
