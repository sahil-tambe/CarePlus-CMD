package com.hms.model;

import java.math.BigDecimal;
import java.time.LocalDate;

public class GoodsReceiptItem {
    private int grnItemId;
    private int grnId;
    private Integer poItemId;
    private int medicineId;
    private Integer batchId;
    private String manufacturerBatchNo;
    private LocalDate expiryDate;
    private LocalDate manufacturingDate;
    private int receivedQty;
    private int acceptedQty;
    private int rejectedQty;
    private BigDecimal unitCost = BigDecimal.ZERO;
    private BigDecimal sellingUnitPrice;
    private BigDecimal mrp;
    private String storageLocation;
    private boolean nearExpiryFlagged;

    public int getGrnItemId() { return grnItemId; }
    public void setGrnItemId(int grnItemId) { this.grnItemId = grnItemId; }
    public int getGrnId() { return grnId; }
    public void setGrnId(int grnId) { this.grnId = grnId; }
    public Integer getPoItemId() { return poItemId; }
    public void setPoItemId(Integer poItemId) { this.poItemId = poItemId; }
    public int getMedicineId() { return medicineId; }
    public void setMedicineId(int medicineId) { this.medicineId = medicineId; }
    public Integer getBatchId() { return batchId; }
    public void setBatchId(Integer batchId) { this.batchId = batchId; }
    public String getManufacturerBatchNo() { return manufacturerBatchNo; }
    public void setManufacturerBatchNo(String manufacturerBatchNo) { this.manufacturerBatchNo = manufacturerBatchNo; }
    public LocalDate getExpiryDate() { return expiryDate; }
    public void setExpiryDate(LocalDate expiryDate) { this.expiryDate = expiryDate; }
    public LocalDate getManufacturingDate() { return manufacturingDate; }
    public void setManufacturingDate(LocalDate manufacturingDate) { this.manufacturingDate = manufacturingDate; }
    public int getReceivedQty() { return receivedQty; }
    public void setReceivedQty(int receivedQty) { this.receivedQty = receivedQty; }
    public int getAcceptedQty() { return acceptedQty; }
    public void setAcceptedQty(int acceptedQty) { this.acceptedQty = acceptedQty; }
    public int getRejectedQty() { return rejectedQty; }
    public void setRejectedQty(int rejectedQty) { this.rejectedQty = rejectedQty; }
    public BigDecimal getUnitCost() { return unitCost; }
    public void setUnitCost(BigDecimal unitCost) { this.unitCost = unitCost; }
    public BigDecimal getSellingUnitPrice() { return sellingUnitPrice; }
    public void setSellingUnitPrice(BigDecimal sellingUnitPrice) { this.sellingUnitPrice = sellingUnitPrice; }
    public BigDecimal getMrp() { return mrp; }
    public void setMrp(BigDecimal mrp) { this.mrp = mrp; }
    public String getStorageLocation() { return storageLocation; }
    public void setStorageLocation(String storageLocation) { this.storageLocation = storageLocation; }
    public boolean isNearExpiryFlagged() { return nearExpiryFlagged; }
    public void setNearExpiryFlagged(boolean nearExpiryFlagged) { this.nearExpiryFlagged = nearExpiryFlagged; }
}
