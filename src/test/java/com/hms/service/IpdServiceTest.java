package com.hms.service;

import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.Bed;
import com.hms.model.IpdAdmission;
import com.hms.repository.IpdRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class IpdServiceTest {

    private IpdService ipdService;
    private StubIpdRepository stubIpdRepo;

    static class StubIpdRepository extends IpdRepository {
        Bed sampleBed;
        IpdAdmission sampleAdmission;

        StubIpdRepository() {
            sampleBed = new Bed();
            sampleBed.setBedId(1);
            sampleBed.setBranchId(1);
            sampleBed.setWardName("General Ward");
            sampleBed.setBedNumber("GW-101");
            sampleBed.setDailyRate(new BigDecimal("1200.00"));
            sampleBed.setStatus("AVAILABLE");

            sampleAdmission = new IpdAdmission();
            sampleAdmission.setAdmissionId(101);
            sampleAdmission.setPatientId(5);
            sampleAdmission.setDoctorId(1);
            sampleAdmission.setBedId(1);
            sampleAdmission.setAdmittedAt(LocalDateTime.now().minusDays(2));
            sampleAdmission.setStatus("ADMITTED");
        }

        @Override
        public List<Bed> findAvailableBeds(int branchId) {
            return List.of(sampleBed);
        }

        @Override
        public List<IpdAdmission> findActiveAdmissions() {
            return List.of(sampleAdmission);
        }

        @Override
        public Bed findBedById(int bedId) {
            if (sampleBed != null && sampleBed.getBedId() == bedId) {
                return sampleBed;
            }
            throw new ResourceNotFoundException("Bed not found with ID: " + bedId);
        }

        @Override
        public Bed findBedById(Connection conn, int bedId) {
            return findBedById(bedId);
        }

        @Override
        public Optional<IpdAdmission> findActiveAdmissionById(int admissionId) {
            if (sampleAdmission != null && sampleAdmission.getAdmissionId() == admissionId) {
                return Optional.of(sampleAdmission);
            }
            return Optional.empty();
        }

        @Override
        public Optional<IpdAdmission> findActiveAdmissionById(Connection conn, int admissionId) {
            return findActiveAdmissionById(admissionId);
        }

        @Override
        public Optional<IpdAdmission> findActiveAdmissionByPatient(int patientId) {
            if (sampleAdmission != null && sampleAdmission.getPatientId() == patientId) {
                return Optional.of(sampleAdmission);
            }
            return Optional.empty();
        }

        @Override
        public IpdAdmission admitPatient(int patientId, int doctorId, int bedId, String notes) {
            IpdAdmission adm = new IpdAdmission();
            adm.setAdmissionId(501);
            adm.setPatientId(patientId);
            adm.setDoctorId(doctorId);
            adm.setBedId(bedId);
            adm.setAdmittedAt(LocalDateTime.now());
            adm.setAdmissionNotes(notes);
            adm.setStatus("ADMITTED");
            return adm;
        }
    }

    @BeforeEach
    void setUp() {
        stubIpdRepo = new StubIpdRepository();
        ipdService = new IpdService(stubIpdRepo, new BillingService());
    }

    @Test
    @DisplayName("Should correctly calculate billable days according to 24-hour ceil rule")
    void shouldCalculateBillableDays() {
        LocalDateTime base = LocalDateTime.of(2026, 11, 20, 10, 0);

        // Same time or under 24 hours -> 1 day
        assertEquals(1L, ipdService.calculateBillableDays(base, base.plusHours(2)));
        assertEquals(1L, ipdService.calculateBillableDays(base, base.plusHours(12)));
        assertEquals(1L, ipdService.calculateBillableDays(base, base.plusHours(24)));

        // 25 hours to 48 hours -> 2 days
        assertEquals(2L, ipdService.calculateBillableDays(base, base.plusHours(25)));
        assertEquals(2L, ipdService.calculateBillableDays(base, base.plusHours(48)));

        // 49 hours -> 3 days
        assertEquals(3L, ipdService.calculateBillableDays(base, base.plusHours(49)));

        // Null timestamps default to 1 day
        assertEquals(1L, ipdService.calculateBillableDays(null, base));
        assertEquals(1L, ipdService.calculateBillableDays(base, null));
        assertEquals(1L, ipdService.calculateBillableDays(null, null));
    }

    @Test
    @DisplayName("Should reject discharge time earlier than admission time")
    void shouldRejectInvalidDischargeTime() {
        LocalDateTime adm = LocalDateTime.of(2026, 11, 20, 10, 0);
        LocalDateTime dis = adm.minusHours(5);

        assertThrows(ValidationException.class, () -> ipdService.calculateBillableDays(adm, dis));
    }

    @Test
    @DisplayName("Should validate admission input IDs")
    void shouldValidateAdmissionInputIds() {
        // Invalid patient ID
        assertThrows(ValidationException.class, () -> ipdService.admitPatient(0, 1, 1, "Notes"));
        assertThrows(ValidationException.class, () -> ipdService.admitPatient(-1, 1, 1, "Notes"));

        // Invalid doctor ID
        assertThrows(ValidationException.class, () -> ipdService.admitPatient(1, 0, 1, "Notes"));

        // Invalid bed ID
        assertThrows(ValidationException.class, () -> ipdService.admitPatient(1, 1, 0, "Notes"));

        // Valid inputs
        IpdAdmission adm = ipdService.admitPatient(1, 1, 1, "Notes");
        assertNotNull(adm);
        assertEquals(501, adm.getAdmissionId());
        assertEquals("ADMITTED", adm.getStatus());
    }

    @Test
    @DisplayName("Should retrieve available beds and active admissions")
    void shouldRetrieveAvailableBedsAndActiveAdmissions() {
        List<Bed> beds = ipdService.getAvailableBeds(1);
        assertNotNull(beds);
        assertEquals(1, beds.size());
        assertEquals("GW-101", beds.get(0).getBedNumber());

        List<IpdAdmission> active = ipdService.getActiveAdmissions();
        assertNotNull(active);
        assertEquals(1, active.size());
        assertEquals(101, active.get(0).getAdmissionId());
    }

    @Test
    @DisplayName("Should retrieve bed by ID and validate invalid bed IDs")
    void shouldRetrieveBedByIdAndValidateBounds() {
        // Valid lookup
        Bed bed = ipdService.getBedById(1);
        assertNotNull(bed);
        assertEquals(1, bed.getBedId());
        assertEquals("General Ward", bed.getWardName());

        // findBedById alias
        assertEquals(bed, ipdService.findBedById(1));

        // Invalid ID bounds
        assertThrows(ValidationException.class, () -> ipdService.getBedById(0));
        assertThrows(ValidationException.class, () -> ipdService.getBedById(-5));
        assertThrows(ValidationException.class, () -> ipdService.findBedById(0));

        // Non-existent bed
        assertThrows(ResourceNotFoundException.class, () -> ipdService.getBedById(999));
    }

    @Test
    @DisplayName("Should retrieve active admission by ID and by Patient ID")
    void shouldRetrieveActiveAdmissionsAndValidateBounds() {
        // Valid lookup by admission ID
        Optional<IpdAdmission> adm = ipdService.findActiveAdmissionById(101);
        assertTrue(adm.isPresent());
        assertEquals(101, adm.get().getAdmissionId());

        // Valid lookup by patient ID
        Optional<IpdAdmission> patientAdm = ipdService.findActiveAdmissionByPatient(5);
        assertTrue(patientAdm.isPresent());
        assertEquals(5, patientAdm.get().getPatientId());

        // Invalid bounds
        assertThrows(ValidationException.class, () -> ipdService.findActiveAdmissionById(0));
        assertThrows(ValidationException.class, () -> ipdService.findActiveAdmissionById(-1));
        assertThrows(ValidationException.class, () -> ipdService.findActiveAdmissionByPatient(0));
        assertThrows(ValidationException.class, () -> ipdService.findActiveAdmissionByPatient(-1));

        // Non-existent lookups return empty optional
        assertTrue(ipdService.findActiveAdmissionById(999).isEmpty());
        assertTrue(ipdService.findActiveAdmissionByPatient(999).isEmpty());
    }

    @Test
    @DisplayName("Should validate discharge admission ID and financial modifiers")
    void shouldValidateDischargeAdmissionIdAndFinancialModifiers() {
        // Invalid admission ID
        assertThrows(ValidationException.class, () ->
                ipdService.dischargeAndGenerateBill(1, 0, Collections.emptyList(),
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, null, 1)
        );

        assertThrows(ValidationException.class, () ->
                ipdService.dischargeAndGenerateBill(1, -1, Collections.emptyList(),
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, null, 1)
        );

        // Negative discount
        assertThrows(ValidationException.class, () ->
                ipdService.dischargeAndGenerateBill(1, 1, Collections.emptyList(),
                        new BigDecimal("-10.00"), BigDecimal.ZERO, BigDecimal.ZERO, null, null, 1)
        );

        // Negative waived amount
        assertThrows(ValidationException.class, () ->
                ipdService.dischargeAndGenerateBill(1, 1, Collections.emptyList(),
                        BigDecimal.ZERO, new BigDecimal("-5.00"), BigDecimal.ZERO, null, null, 1)
        );

        // Negative payment
        assertThrows(ValidationException.class, () ->
                ipdService.dischargeAndGenerateBill(1, 1, Collections.emptyList(),
                        BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("-1.00"), null, null, 1)
        );
    }

    @Test
    @DisplayName("Should support default no-arg constructor")
    void shouldSupportDefaultConstructor() {
        assertDoesNotThrow(() -> new IpdService());
    }
}
