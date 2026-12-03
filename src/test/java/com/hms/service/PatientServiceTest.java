package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.Gender;
import com.hms.model.Patient;
import com.hms.repository.PatientRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class PatientServiceTest {

    private PatientService patientService;
    private StubPatientRepository stubRepository;

    static class StubPatientRepository extends PatientRepository {
        boolean duplicateToReturn = false;
        Patient savedPatient = null;

        @Override
        public boolean existsDuplicate(String phone, String fullName) {
            return duplicateToReturn;
        }

        @Override
        public List<Patient> findPotentialDuplicates(
                String phone, String fullName, java.time.LocalDate dob, String abhaId) {
            return Collections.emptyList();
        }

        @Override
        public Patient save(Patient patient) {
            patient.setPatientId(999);
            patient.setUhid("HMS-2026-9999");
            this.savedPatient = patient;
            return patient;
        }

        @Override
        public Optional<Patient> findByUhid(String uhid) {
            if ("HMS-2026-0001".equalsIgnoreCase(uhid)) {
                Patient p = new Patient();
                p.setPatientId(1);
                p.setUhid(uhid);
                p.setFullName("Aarav Sharma");
                p.setPhone("9876543210");
                p.setAge(30);
                p.setGender(Gender.MALE);
                return Optional.of(p);
            }
            return Optional.empty();
        }

        @Override
        public List<Patient> search(String keyword) {
            return Collections.emptyList();
        }
    }

    @BeforeEach
    void setUp() {
        stubRepository = new StubPatientRepository();
        patientService = new PatientService(stubRepository);
    }

    @Test
    @DisplayName("Should register valid patient successfully")
    void shouldRegisterValidPatient() {
        Patient registered = patientService.registerPatient(
                "Aarav Sharma", "9876543210", 30, Gender.MALE,
                "12345678901234", "O+", "None", "Walk-in", "Mumbai"
        );

        assertNotNull(registered);
        assertEquals("Aarav Sharma", registered.getFullName());
        assertEquals("9876543210", registered.getPhone());
        assertEquals("HMS-2026-9999", registered.getUhid());
    }

    @Test
    @DisplayName("Should reject invalid or short patient name")
    void shouldRejectInvalidPatientName() {
        assertThrows(ValidationException.class, () ->
                patientService.registerPatient("", "9876543210", 25, Gender.FEMALE, null, null, null, null, null));

        assertThrows(ValidationException.class, () ->
                patientService.registerPatient("A", "9876543210", 25, Gender.FEMALE, null, null, null, null, null));
    }

    @Test
    @DisplayName("Should validate 10-digit Indian mobile number")
    void shouldValidateIndianMobileNumber() {
        // Valid prefixes: 6, 7, 8, 9
        assertDoesNotThrow(() ->
                patientService.registerPatient("Priya Nair", "9876543210", 28, Gender.FEMALE, null, null, null, null, null));
        assertDoesNotThrow(() ->
                patientService.registerPatient("Rahul V", "8123456789", 28, Gender.MALE, null, null, null, null, null));
        assertDoesNotThrow(() ->
                patientService.registerPatient("Sneha K", "7000000001", 28, Gender.FEMALE, null, null, null, null, null));
        assertDoesNotThrow(() ->
                patientService.registerPatient("Karan M", "6300000002", 28, Gender.MALE, null, null, null, null, null));

        // Invalid: Less than 10 digits
        assertThrows(ValidationException.class, () ->
                patientService.registerPatient("Priya Nair", "987654321", 28, Gender.FEMALE, null, null, null, null, null));

        // Invalid: More than 10 digits
        assertThrows(ValidationException.class, () ->
                patientService.registerPatient("Priya Nair", "98765432100", 28, Gender.FEMALE, null, null, null, null, null));

        // Invalid prefix: Starts with 5, 1, 0
        assertThrows(ValidationException.class, () ->
                patientService.registerPatient("Priya Nair", "5876543210", 28, Gender.FEMALE, null, null, null, null, null));

        // Invalid: Contains characters
        assertThrows(ValidationException.class, () ->
                patientService.registerPatient("Priya Nair", "98765ABCD0", 28, Gender.FEMALE, null, null, null, null, null));
    }

    @Test
    @DisplayName("Should validate age bounds (0 - 125)")
    void shouldValidateAgeBounds() {
        // Valid edge cases
        assertDoesNotThrow(() ->
                patientService.registerPatient("Newborn Baby", "9876543210", 0, Gender.OTHER, null, null, null, null, null));
        assertDoesNotThrow(() ->
                patientService.registerPatient("Elder Person", "9876543210", 125, Gender.FEMALE, null, null, null, null, null));

        // Negative age
        assertThrows(ValidationException.class, () ->
                patientService.registerPatient("Invalid Age", "9876543210", -1, Gender.MALE, null, null, null, null, null));

        // Age over 125
        assertThrows(ValidationException.class, () ->
                patientService.registerPatient("Invalid Age", "9876543210", 126, Gender.MALE, null, null, null, null, null));
    }

    @Test
    @DisplayName("Should validate ABHA ID format when provided")
    void shouldValidateAbhaFormat() {
        // Valid 14-digit with hyphens
        assertDoesNotThrow(() ->
                patientService.registerPatient("Aarav Sharma", "9876543210", 30, Gender.MALE,
                        "12-3456-7890-1234", null, null, null, null));

        // Invalid ABHA digits
        assertThrows(ValidationException.class, () ->
                patientService.registerPatient("Aarav Sharma", "9876543210", 30, Gender.MALE,
                        "12345", null, null, null, null));

        assertThrows(ValidationException.class, () ->
                patientService.registerPatient("Aarav Sharma", "9876543210", 30, Gender.MALE,
                        "123456789012345", null, null, null, null));
    }

    @Test
    @DisplayName("Should prevent unintended duplicate patient registration")
    void shouldPreventDuplicatePatientRegistration() {
        stubRepository.duplicateToReturn = true;

        ValidationException ex = assertThrows(ValidationException.class, () ->
                patientService.registerPatient("Aarav Sharma", "9876543210", 30, Gender.MALE,
                        null, null, null, null, null));

        assertTrue(ex.getMessage().contains("already exists"));
    }
}
