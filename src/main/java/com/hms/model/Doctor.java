package com.hms.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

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
    private boolean active = true;
    private Integer departmentId;
    private String departmentName;
    private String registrationNo;
    private String registrationCouncil;
    private int experienceYears;
    private String contactPhone;
    private String email;
    private String employmentType = "FULL_TIME";
    private boolean availableForAppointments = true;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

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

    public Integer getDepartmentId() {
        return departmentId;
    }

    public void setDepartmentId(Integer departmentId) {
        this.departmentId = departmentId;
    }

    public String getDepartmentName() {
        return departmentName;
    }

    public void setDepartmentName(String departmentName) {
        this.departmentName = departmentName;
    }

    public String getRegistrationNo() {
        return registrationNo;
    }

    public void setRegistrationNo(String registrationNo) {
        this.registrationNo = registrationNo;
    }

    public String getRegistrationCouncil() {
        return registrationCouncil;
    }

    public void setRegistrationCouncil(String registrationCouncil) {
        this.registrationCouncil = registrationCouncil;
    }

    public int getExperienceYears() {
        return experienceYears;
    }

    public void setExperienceYears(int experienceYears) {
        this.experienceYears = experienceYears;
    }

    public String getContactPhone() {
        return contactPhone;
    }

    public void setContactPhone(String contactPhone) {
        this.contactPhone = contactPhone;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getEmploymentType() {
        return employmentType;
    }

    public void setEmploymentType(String employmentType) {
        this.employmentType = employmentType;
    }

    public boolean isAvailableForAppointments() {
        return availableForAppointments;
    }

    public void setAvailableForAppointments(boolean availableForAppointments) {
        this.availableForAppointments = availableForAppointments;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}