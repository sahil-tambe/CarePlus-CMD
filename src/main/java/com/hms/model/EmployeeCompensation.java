package com.hms.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public class EmployeeCompensation {
    private int compensationId;
    private int branchId = 1;
    private int employeeUserId;
    private String compensationPeriod;
    private BigDecimal baseAmount = BigDecimal.ZERO;
    private BigDecimal additionalAmount = BigDecimal.ZERO;
    private BigDecimal deductionsAmount = BigDecimal.ZERO;
    private BigDecimal netPayable = BigDecimal.ZERO;
    private Integer expenseId;
    private String paymentStatus = "PENDING";
    private LocalDate paymentDate;
    private int recordedBy;
    private OffsetDateTime createdAt;

    public int getCompensationId() { return compensationId; }
    public void setCompensationId(int compensationId) { this.compensationId = compensationId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public int getEmployeeUserId() { return employeeUserId; }
    public void setEmployeeUserId(int employeeUserId) { this.employeeUserId = employeeUserId; }
    public String getCompensationPeriod() { return compensationPeriod; }
    public void setCompensationPeriod(String compensationPeriod) { this.compensationPeriod = compensationPeriod; }
    public BigDecimal getBaseAmount() { return baseAmount; }
    public void setBaseAmount(BigDecimal baseAmount) { this.baseAmount = baseAmount; }
    public BigDecimal getAdditionalAmount() { return additionalAmount; }
    public void setAdditionalAmount(BigDecimal additionalAmount) { this.additionalAmount = additionalAmount; }
    public BigDecimal getDeductionsAmount() { return deductionsAmount; }
    public void setDeductionsAmount(BigDecimal deductionsAmount) { this.deductionsAmount = deductionsAmount; }
    public BigDecimal getNetPayable() { return netPayable; }
    public void setNetPayable(BigDecimal netPayable) { this.netPayable = netPayable; }
    public Integer getExpenseId() { return expenseId; }
    public void setExpenseId(Integer expenseId) { this.expenseId = expenseId; }
    public String getPaymentStatus() { return paymentStatus; }
    public void setPaymentStatus(String paymentStatus) { this.paymentStatus = paymentStatus; }
    public LocalDate getPaymentDate() { return paymentDate; }
    public void setPaymentDate(LocalDate paymentDate) { this.paymentDate = paymentDate; }
    public int getRecordedBy() { return recordedBy; }
    public void setRecordedBy(int recordedBy) { this.recordedBy = recordedBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
