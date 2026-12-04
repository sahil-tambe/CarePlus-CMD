package com.hms.model;

import java.time.OffsetDateTime;

public class MedicineReturn {
    private int returnId;
    private int branchId = 1;
    private String returnNo;
    private String returnType; // PATIENT_RETURN or SUPPLIER_RETURN
    private Integer invoiceId;
    private int batchId;
    private int medicineId;
    private Integer supplierId;
    private int quantity;
    private String reason;
    private String inspectionOutcome;
    private boolean restocked;
    private Integer approvalRequestId;
    private int processedBy;
    private OffsetDateTime createdAt;

    public int getReturnId() { return returnId; }
    public void setReturnId(int returnId) { this.returnId = returnId; }
    public int getBranchId() { return branchId; }
    public void setBranchId(int branchId) { this.branchId = branchId; }
    public String getReturnNo() { return returnNo; }
    public void setReturnNo(String returnNo) { this.returnNo = returnNo; }
    public String getReturnType() { return returnType; }
    public void setReturnType(String returnType) { this.returnType = returnType; }
    public Integer getInvoiceId() { return invoiceId; }
    public void setInvoiceId(Integer invoiceId) { this.invoiceId = invoiceId; }
    public int getBatchId() { return batchId; }
    public void setBatchId(int batchId) { this.batchId = batchId; }
    public int getMedicineId() { return medicineId; }
    public void setMedicineId(int medicineId) { this.medicineId = medicineId; }
    public Integer getSupplierId() { return supplierId; }
    public void setSupplierId(Integer supplierId) { this.supplierId = supplierId; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getInspectionOutcome() { return inspectionOutcome; }
    public void setInspectionOutcome(String inspectionOutcome) { this.inspectionOutcome = inspectionOutcome; }
    public boolean isRestocked() { return restocked; }
    public void setRestocked(boolean restocked) { this.restocked = restocked; }
    public Integer getApprovalRequestId() { return approvalRequestId; }
    public void setApprovalRequestId(Integer approvalRequestId) { this.approvalRequestId = approvalRequestId; }
    public int getProcessedBy() { return processedBy; }
    public void setProcessedBy(int processedBy) { this.processedBy = processedBy; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
