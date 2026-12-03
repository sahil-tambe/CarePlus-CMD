package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.Gender;
import com.hms.model.Patient;
import com.hms.repository.PatientRepository;

import java.util.Collections;
import java.util.List;

public class PatientService {
    private final PatientRepository patientRepository;

    public PatientService(PatientRepository patientRepository) {
        this.patientRepository = patientRepository;
    }

    public Patient registerPatient(Patient patient, boolean allowDuplicateOverride) {
        if (patient == null) {
            throw new ValidationException("Patient information cannot be null.");
        }
        if (patient.getFullName() == null || patient.getFullName().trim().isEmpty()) {
            throw new ValidationException("Patient full name is required.");
        }
        String cleanName = patient.getFullName().trim();
        if (cleanName.length() < 2 || cleanName.length() > 100) {
            throw new ValidationException("Patient full name must be between 2 and 100 characters.");
        }

        // Validate 10-digit Indian Mobile Number (starts with 6-9, exactly 10 digits)
        if (patient.getPhone() == null) {
            throw new ValidationException("Phone number is required.");
        }
        String cleanPhone = patient.getPhone().trim().replaceAll("[\\s\\-\\+]", "");
        if (cleanPhone.startsWith("91") && cleanPhone.length() == 12) {
            cleanPhone = cleanPhone.substring(2);
        }
        if (!cleanPhone.matches("^[6-9]\\d{9}$")) {
            throw new ValidationException("Invalid Indian mobile number. Must be a 10-digit number starting with 6, 7, 8, or 9.");
        }
        patient.setPhone(cleanPhone);
        patient.setFullName(cleanName);

        // Validate Age (0 to 125)
        if (patient.getAge() < 0 || patient.getAge() > 125) {
            throw new ValidationException("Patient age must be between 0 and 125.");
        }

        // Validate Gender
        if (patient.getGender() == null) {
            throw new ValidationException("Gender is required (MALE, FEMALE, or OTHER).");
        }

        // Validate ABHA ID if provided (14 digits or XX-XXXX-XXXX-XXXX)
        if (patient.getAbhaId() != null && !patient.getAbhaId().trim().isEmpty()) {
            String cleanAbha = patient.getAbhaId().trim();
            String digitsOnly = cleanAbha.replaceAll("[\\s\\-]", "");
            if (!digitsOnly.matches("^\\d{14}$")) {
                throw new ValidationException("Invalid ABHA ID format. Must be a 14-digit number (e.g. 14-1234-5678-9012).");
            }
            patient.setAbhaId(digitsOnly);
        } else {
            patient.setAbhaId(null);
        }

        // Duplicate Check (Same Phone and Name)
        if (!allowDuplicateOverride && patientRepository.existsDuplicate(cleanPhone, cleanName)) {
            throw new ValidationException(
                    "Duplicate patient warning: A patient with name '" + cleanName + "' and phone '" + cleanPhone + "' already exists. Enable duplicate override if intentional.");
        }

        return patientRepository.save(patient);
    }

    public Patient registerPatient(String fullName, String phone, int age, Gender gender,
                                   String abhaId, String bloodGroup, String allergies,
                                   String referralSource, String address) {
        Patient p = new Patient();
        p.setFullName(fullName);
        p.setPhone(phone);
        p.setAge(age);
        p.setGender(gender);
        p.setAbhaId(abhaId);
        p.setBloodGroup(bloodGroup);
        p.setAllergies(allergies);
        p.setReferralSource(referralSource);
        p.setAddress(address);
        return registerPatient(p, false);
    }

    public Patient findByUhid(String uhid) {
        if (uhid == null || uhid.trim().isEmpty()) {
            throw new ValidationException("UHID cannot be blank.");
        }
        return patientRepository.findByUhid(uhid.trim())
                .orElseThrow(() -> new ValidationException("No patient found with UHID: " + uhid.trim()));
    }

    public List<Patient> searchPatients(String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return Collections.emptyList();
        }
        return patientRepository.search(keyword.trim());
    }
}
