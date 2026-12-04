package com.hms.model;

import java.math.BigDecimal;

public class LabOrderItem {
    private int orderItemId;
    private int orderId;
    private int testId;
    private String testNameSnapshot;
    private BigDecimal priceSnapshot = BigDecimal.ZERO;
    private String status = "ORDERED";

    public int getOrderItemId() { return orderItemId; }
    public void setOrderItemId(int orderItemId) { this.orderItemId = orderItemId; }
    public int getOrderId() { return orderId; }
    public void setOrderId(int orderId) { this.orderId = orderId; }
    public int getTestId() { return testId; }
    public void setTestId(int testId) { this.testId = testId; }
    public String getTestNameSnapshot() { return testNameSnapshot; }
    public void setTestNameSnapshot(String testNameSnapshot) { this.testNameSnapshot = testNameSnapshot; }
    public BigDecimal getPriceSnapshot() { return priceSnapshot; }
    public void setPriceSnapshot(BigDecimal priceSnapshot) { this.priceSnapshot = priceSnapshot; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}
