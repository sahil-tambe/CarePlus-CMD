package com.hms.model;

public class PrescriptionItem {
    private int rxItemId;
    private int prescriptionId;
    private Integer medicineId;
    private String medicineNameSnapshot;
    private String strength;
    private String dosageInstructions;
    private String route;
    private String frequency;
    private String durationText;
    private int prescribedQty;
    private int dispensedQty;
    private String specialInstructions;
    private String authorizedSubstitutionNote;

    public int getRxItemId() { return rxItemId; }
    public void setRxItemId(int rxItemId) { this.rxItemId = rxItemId; }
    public int getPrescriptionId() { return prescriptionId; }
    public void setPrescriptionId(int prescriptionId) { this.prescriptionId = prescriptionId; }
    public Integer getMedicineId() { return medicineId; }
    public void setMedicineId(Integer medicineId) { this.medicineId = medicineId; }
    public String getMedicineNameSnapshot() { return medicineNameSnapshot; }
    public void setMedicineNameSnapshot(String medicineNameSnapshot) { this.medicineNameSnapshot = medicineNameSnapshot; }
    public String getStrength() { return strength; }
    public void setStrength(String strength) { this.strength = strength; }
    public String getDosageInstructions() { return dosageInstructions; }
    public void setDosageInstructions(String dosageInstructions) { this.dosageInstructions = dosageInstructions; }
    public String getRoute() { return route; }
    public void setRoute(String route) { this.route = route; }
    public String getFrequency() { return frequency; }
    public void setFrequency(String frequency) { this.frequency = frequency; }
    public String getDurationText() { return durationText; }
    public void setDurationText(String durationText) { this.durationText = durationText; }
    public int getPrescribedQty() { return prescribedQty; }
    public void setPrescribedQty(int prescribedQty) { this.prescribedQty = prescribedQty; }
    public int getDispensedQty() { return dispensedQty; }
    public void setDispensedQty(int dispensedQty) { this.dispensedQty = dispensedQty; }
    public int getRemainingQty() { return Math.max(0, prescribedQty - dispensedQty); }
    public String getSpecialInstructions() { return specialInstructions; }
    public void setSpecialInstructions(String specialInstructions) { this.specialInstructions = specialInstructions; }
    public String getAuthorizedSubstitutionNote() { return authorizedSubstitutionNote; }
    public void setAuthorizedSubstitutionNote(String authorizedSubstitutionNote) { this.authorizedSubstitutionNote = authorizedSubstitutionNote; }
}
