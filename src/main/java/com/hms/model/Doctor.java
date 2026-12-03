package com.hms.model;

import java.math.BigDecimal;

public class Doctor {
    private int doctorId;
    private int branchId;
    private Integer userId;
    private String fullName;
    private String specialization;
    private String qualification;
    private BigDecimal newVisitFee;
    private BigDecimal followupFee;
    private String roomNo;
    private boolean active;

    public int getDoctorId() {
        return doctorId;
    }

    public void setDoctorId(int doctorId) {
        this.doctorId = doctorId;
    }

    public int getBranchId() {
        return branchId;
    }

    public void setBranchId(int branchId) {
        this.branchId = branchId;
    }

    public Integer getUserId() {
        return userId;
    }

    public void setUserId(Integer userId) {
        this.userId = userId;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getSpecialization() {
        return specialization;
    }

    public void setSpecialization(String specialization) {
        this.specialization = specialization;
    }

    public String getQualification() {
        return qualification;
    }

    public void setQualification(String qualification) {
        this.qualification = qualification;
    }

    public BigDecimal getNewVisitFee() {
        return newVisitFee;
    }

    public void setNewVisitFee(BigDecimal newVisitFee) {
        this.newVisitFee = newVisitFee;
    }

    public BigDecimal getFollowupFee() {
        return followupFee;
    }

    public void setFollowupFee(BigDecimal followupFee) {
        this.followupFee = followupFee;
    }

    public String getRoomNo() {
        return roomNo;
    }

    public void setRoomNo(String roomNo) {
        this.roomNo = roomNo;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}