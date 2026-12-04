package com.hms.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public class DiscountPolicy {
    private int policyId;
    private int branchId = 1;
    private String policyName;
    private BigDecimal maxAutoPercent = new BigDecimal("5.00");
    private BigDecimal maxApprovalPercent = new BigDecimal("20.00");
    private BigDecimal maxFixedAmount = new BigDecimal("5000.00");
    private boolean allowWaiver = true;
    private String serviceCategory;
    private Integer departmentId;
    private boolean active = true;
    private Integer updatedBy;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public int getPolicyId() { return policyId; }
    public void setPolicyId(int policyId) { this.policyId = policyId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public String getPolicyName() { return policyName; }
    public void setPolicyName(String policyName) { this.policyName = policyName; }
    public BigDecimal getMaxAutoPercent() { return maxAutoPercent; }
    public void setMaxAutoPercent(BigDecimal maxAutoPercent) { this.maxAutoPercent = maxAutoPercent; }
    public BigDecimal getMaxApprovalPercent() { return maxApprovalPercent; }
    public void setMaxApprovalPercent(BigDecimal maxApprovalPercent) { this.maxApprovalPercent = maxApprovalPercent; }
    public BigDecimal getMaxFixedAmount() { return maxFixedAmount; }
    public void setMaxFixedAmount(BigDecimal maxFixedAmount) { this.maxFixedAmount = maxFixedAmount; }
    public boolean isAllowWaiver() { return allowWaiver; }
    public void setAllowWaiver(boolean allowWaiver) { this.allowWaiver = allowWaiver; }
    public String getServiceCategory() { return serviceCategory; }
    public void setServiceCategory(String serviceCategory) { this.serviceCategory = serviceCategory; }
    public Integer getDepartmentId() { return departmentId; }
    public void setDepartmentId(Integer departmentId) { this.departmentId = departmentId; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Integer getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(Integer updatedBy) { this.updatedBy = updatedBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
