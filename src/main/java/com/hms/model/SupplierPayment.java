package com.hms.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public class SupplierPayment {
    private int supplierPaymentId;
    private int branchId = 1;
    private int supplierInvoiceId;
    private int supplierId;
    private BigDecimal amount = BigDecimal.ZERO;
    private LocalDate paymentDate;
    private String paymentMode;
    private String referenceNo;
    private int paidBy;
    private OffsetDateTime createdAt;

    public int getSupplierPaymentId() { return supplierPaymentId; }
    public void setSupplierPaymentId(int supplierPaymentId) { this.supplierPaymentId = supplierPaymentId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public int getSupplierInvoiceId() { return supplierInvoiceId; }
    public void setSupplierInvoiceId(int supplierInvoiceId) { this.supplierInvoiceId = supplierInvoiceId; }
    public int getSupplierId() { return supplierId; }
    public void setSupplierId(int supplierId) { this.supplierId = supplierId; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public LocalDate getPaymentDate() { return paymentDate; }
    public void setPaymentDate(LocalDate paymentDate) { this.paymentDate = paymentDate; }
    public String getPaymentMode() { return paymentMode; }
    public void setPaymentMode(String paymentMode) { this.paymentMode = paymentMode; }
    public String getReferenceNo() { return referenceNo; }
    public void setReferenceNo(String referenceNo) { this.referenceNo = referenceNo; }
    public int getPaidBy() { return paidBy; }
    public void setPaidBy(int paidBy) { this.paidBy = paidBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
