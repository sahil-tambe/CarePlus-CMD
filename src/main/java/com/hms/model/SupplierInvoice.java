package com.hms.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public class SupplierInvoice {
    private int supplierInvoiceId;
    private int branchId = 1;
    private int grnId;
    private int supplierId;
    private String invoiceNo;
    private BigDecimal totalAmount = BigDecimal.ZERO;
    private BigDecimal paidAmount = BigDecimal.ZERO;
    private BigDecimal creditAmount = BigDecimal.ZERO;
    private String status = "UNPAID";
    private OffsetDateTime createdAt;

    public int getSupplierInvoiceId() { return supplierInvoiceId; }
    public void setSupplierInvoiceId(int supplierInvoiceId) { this.supplierInvoiceId = supplierInvoiceId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public int getGrnId() { return grnId; }
    public void setGrnId(int grnId) { this.grnId = grnId; }
    public int getSupplierId() { return supplierId; }
    public void setSupplierId(int supplierId) { this.supplierId = supplierId; }
    public String getInvoiceNo() { return invoiceNo; }
    public void setInvoiceNo(String invoiceNo) { this.invoiceNo = invoiceNo; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
    public BigDecimal getPaidAmount() { return paidAmount; }
    public void setPaidAmount(BigDecimal paidAmount) { this.paidAmount = paidAmount; }
    public BigDecimal getCreditAmount() { return creditAmount; }
    public void setCreditAmount(BigDecimal creditAmount) { this.creditAmount = creditAmount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }

    public BigDecimal getBalanceDue() {
        BigDecimal due = totalAmount.subtract(paidAmount).subtract(creditAmount);
        return due.signum() < 0 ? BigDecimal.ZERO : due;
    }
}
