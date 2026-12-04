package com.hms.model;

import java.math.BigDecimal;

public class PurchaseOrderItem {
    private int poItemId;
    private int poId;
    private int medicineId;
    private int orderedQty;
    private int receivedQty;
    private BigDecimal agreedUnitCost = BigDecimal.ZERO;
    private BigDecimal lineTotal = BigDecimal.ZERO;

    public int getPoItemId() { return poItemId; }
    public void setPoItemId(int poItemId) { this.poItemId = poItemId; }
    public int getPoId() { return poId; }
    public void setPoId(int poId) { this.poId = poId; }
    public int getMedicineId() { return medicineId; }
    public void setMedicineId(int medicineId) { this.medicineId = medicineId; }
    public int getOrderedQty() { return orderedQty; }
    public void setOrderedQty(int orderedQty) { this.orderedQty = orderedQty; }
    public int getReceivedQty() { return receivedQty; }
    public void setReceivedQty(int receivedQty) { this.receivedQty = receivedQty; }
    public BigDecimal getAgreedUnitCost() { return agreedUnitCost; }
    public void setAgreedUnitCost(BigDecimal agreedUnitCost) { this.agreedUnitCost = agreedUnitCost; }
    public BigDecimal getLineTotal() { return lineTotal; }
    public void setLineTotal(BigDecimal lineTotal) { this.lineTotal = lineTotal; }
    public int getRemainingQty() { return Math.max(0, orderedQty - receivedQty); }
}
