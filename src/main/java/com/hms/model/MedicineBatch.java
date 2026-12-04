package com.hms.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public class MedicineBatch {
    private int batchId;
    private int branchId = 1;
    private int medicineId;
    private Integer supplierId;
    private String manufacturerBatchNo;
    private LocalDate manufacturingDate;
    private LocalDate expiryDate;
    private int receivedQty;
    private int availableQty;
    private BigDecimal purchaseUnitCost;
    private BigDecimal sellingUnitPrice = BigDecimal.ZERO;
    private BigDecimal mrp;
    private LocalDate receivedDate;
    private String storageLocation;
    private BatchStatus status = BatchStatus.AVAILABLE;
    private boolean legacyIncomplete;
    private String quarantineReason;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public int getBatchId() { return batchId; }
    public void setBatchId(int batchId) { this.batchId = batchId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public int getMedicineId() { return medicineId; }
    public void setMedicineId(int medicineId) { this.medicineId = medicineId; }
    public Integer getSupplierId() { return supplierId; }
    public void setSupplierId(Integer supplierId) { this.supplierId = supplierId; }
    public String getManufacturerBatchNo() { return manufacturerBatchNo; }
    public void setManufacturerBatchNo(String manufacturerBatchNo) { this.manufacturerBatchNo = manufacturerBatchNo; }
    public LocalDate getManufacturingDate() { return manufacturingDate; }
    public void setManufacturingDate(LocalDate manufacturingDate) { this.manufacturingDate = manufacturingDate; }
    public LocalDate getExpiryDate() { return expiryDate; }
    public void setExpiryDate(LocalDate expiryDate) { this.expiryDate = expiryDate; }
    public int getReceivedQty() { return receivedQty; }
    public void setReceivedQty(int receivedQty) { this.receivedQty = receivedQty; }
    public int getAvailableQty() { return availableQty; }
    public void setAvailableQty(int availableQty) { this.availableQty = availableQty; }
    public BigDecimal getPurchaseUnitCost() { return purchaseUnitCost; }
    public void setPurchaseUnitCost(BigDecimal purchaseUnitCost) { this.purchaseUnitCost = purchaseUnitCost; }
    public BigDecimal getSellingUnitPrice() { return sellingUnitPrice; }
    public void setSellingUnitPrice(BigDecimal sellingUnitPrice) { this.sellingUnitPrice = sellingUnitPrice; }
    public BigDecimal getMrp() { return mrp; }
    public void setMrp(BigDecimal mrp) { this.mrp = mrp; }
    public LocalDate getReceivedDate() { return receivedDate; }
    public void setReceivedDate(LocalDate receivedDate) { this.receivedDate = receivedDate; }
    public String getStorageLocation() { return storageLocation; }
    public void setStorageLocation(String storageLocation) { this.storageLocation = storageLocation; }
    public BatchStatus getStatus() { return status; }
    public void setStatus(BatchStatus status) { this.status = status; }
    public boolean isLegacyIncomplete() { return legacyIncomplete; }
    public void setLegacyIncomplete(boolean legacyIncomplete) { this.legacyIncomplete = legacyIncomplete; }
    public String getQuarantineReason() { return quarantineReason; }
    public void setQuarantineReason(String quarantineReason) { this.quarantineReason = quarantineReason; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }

    public boolean isSellable(LocalDate today) {
        return status == BatchStatus.AVAILABLE
                && availableQty > 0
                && !legacyIncomplete
                && expiryDate != null
                && expiryDate.isAfter(today);
    }
}
