package com.hms.model;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

public class LabOrder {
    private int orderId;
    private int branchId = 1;
    private String orderNo;
    private int patientId;
    private int orderingDoctorId;
    private int orderedByUserId;
    private Integer encounterId;
    private Integer admissionId;
    private String priority = "ROUTINE"; // ROUTINE, URGENT, STAT
    private String clinicalInstructions;
    private String status = "ORDERED";
    private Integer invoiceId;
    private OffsetDateTime orderedAt;
    private OffsetDateTime updatedAt;
    private List<LabOrderItem> items = new ArrayList<>();

    public int getOrderId() { return orderId; }
    public void setOrderId(int orderId) { this.orderId = orderId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public String getOrderNo() { return orderNo; }
    public void setOrderNo(String orderNo) { this.orderNo = orderNo; }
    public int getPatientId() { return patientId; }
    public void setPatientId(int patientId) { this.patientId = patientId; }
    public int getOrderingDoctorId() { return orderingDoctorId; }
    public void setOrderingDoctorId(int orderingDoctorId) { this.orderingDoctorId = orderingDoctorId; }
    public int getOrderedByUserId() { return orderedByUserId; }
    public void setOrderedByUserId(int orderedByUserId) { this.orderedByUserId = orderedByUserId; }
    public Integer getEncounterId() { return encounterId; }
    public void setEncounterId(Integer encounterId) { this.encounterId = encounterId; }
    public Integer getAdmissionId() { return admissionId; }
    public void setAdmissionId(Integer admissionId) { this.admissionId = admissionId; }
    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }
    public String getClinicalInstructions() { return clinicalInstructions; }
    public void setClinicalInstructions(String clinicalInstructions) { this.clinicalInstructions = clinicalInstructions; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getInvoiceId() { return invoiceId; }
    public void setInvoiceId(Integer invoiceId) { this.invoiceId = invoiceId; }
    public OffsetDateTime getOrderedAt() { return orderedAt; }
    public void setOrderedAt(OffsetDateTime orderedAt) { this.orderedAt = orderedAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public List<LabOrderItem> getItems() { return items; }
    public void setItems(List<LabOrderItem> items) { this.items = items; }
}
