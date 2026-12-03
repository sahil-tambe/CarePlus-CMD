package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.Appointment;
import com.hms.model.AppointmentStatus;
import com.hms.model.Doctor;
import com.hms.model.VisitType;
import com.hms.repository.AppointmentRepository;
import com.hms.repository.DoctorRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class AppointmentServiceTest {

    private AppointmentService appointmentService;
    private StubAppointmentRepo stubApptRepo;
    private StubDoctorRepo stubDocRepo;

    static class StubDoctorRepo extends DoctorRepository {
        Doctor activeDoctor;
        Doctor inactiveDoctor;

        StubDoctorRepo() {
            activeDoctor = new Doctor();
            activeDoctor.setDoctorId(1);
            activeDoctor.setFullName("Dr. Rajesh Mehta");
            activeDoctor.setActive(true);
            activeDoctor.setNewVisitFee(new BigDecimal("600.00"));
            activeDoctor.setFollowupFee(new BigDecimal("350.00"));

            inactiveDoctor = new Doctor();
            inactiveDoctor.setDoctorId(2);
            inactiveDoctor.setFullName("Dr. Inactive Doctor");
            inactiveDoctor.setActive(false);
            inactiveDoctor.setNewVisitFee(new BigDecimal("500.00"));
            inactiveDoctor.setFollowupFee(new BigDecimal("300.00"));
        }

        @Override
        public Optional<Doctor> findById(int doctorId) {
            if (doctorId == 1) return Optional.of(activeDoctor);
            if (doctorId == 2) return Optional.of(inactiveDoctor);
            return Optional.empty();
        }
    }

    static class StubAppointmentRepo extends AppointmentRepository {
        Appointment savedAppointment;
        Appointment existingAppointment;

        @Override
        public Appointment save(Appointment appt) {
            appt.setAppointmentId(101);
            appt.setTokenNo(1);
            this.savedAppointment = appt;
            return appt;
        }

        @Override
        public Optional<Appointment> findById(int appointmentId) {
            if (existingAppointment != null && existingAppointment.getAppointmentId() == appointmentId) {
                return Optional.of(existingAppointment);
            }
            return Optional.empty();
        }

        @Override
        public void updateStatus(int appointmentId, AppointmentStatus status) {
            if (existingAppointment != null && existingAppointment.getAppointmentId() == appointmentId) {
                existingAppointment.setStatus(status);
            }
        }
    }

    @BeforeEach
    void setUp() {
        stubApptRepo = new StubAppointmentRepo();
        stubDocRepo = new StubDoctorRepo();
        appointmentService = new AppointmentService(stubApptRepo, stubDocRepo);
    }

    @Test
    @DisplayName("Should book appointment with valid date, time, and active doctor")
    void shouldBookValidAppointment() {
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        LocalTime slot = LocalTime.of(10, 30);

        Appointment appt = appointmentService.bookAppointment(
                1, 1, 1, tomorrow, slot, VisitType.NEW, "Fever"
        );

        assertNotNull(appt);
        assertEquals(101, appt.getAppointmentId());
        assertEquals(AppointmentStatus.BOOKED, appt.getStatus());
        assertEquals(1, appt.getTokenNo());
    }

    @Test
    @DisplayName("Should reject past appointment dates")
    void shouldRejectPastDate() {
        LocalDate yesterday = LocalDate.now().minusDays(1);
        LocalTime slot = LocalTime.of(10, 0);

        ValidationException ex = assertThrows(ValidationException.class, () ->
                appointmentService.bookAppointment(1, 1, 1, yesterday, slot, VisitType.NEW, "Fever")
        );
        assertTrue(ex.getMessage().contains("past"));
    }

    @Test
    @DisplayName("Should reject slots outside clinic operating hours (08:00 to 21:00)")
    void shouldRejectSlotsOutsideOperatingHours() {
        LocalDate tomorrow = LocalDate.now().plusDays(1);

        // Before 08:00
        assertThrows(ValidationException.class, () ->
                appointmentService.bookAppointment(1, 1, 1, tomorrow, LocalTime.of(7, 30), VisitType.NEW, null)
        );

        // After 21:00
        assertThrows(ValidationException.class, () ->
                appointmentService.bookAppointment(1, 1, 1, tomorrow, LocalTime.of(21, 30), VisitType.NEW, null)
        );

        // Valid edge hours
        assertDoesNotThrow(() ->
                appointmentService.bookAppointment(1, 1, 1, tomorrow, LocalTime.of(8, 0), VisitType.NEW, null)
        );
        assertDoesNotThrow(() ->
                appointmentService.bookAppointment(1, 1, 1, tomorrow, LocalTime.of(21, 0), VisitType.NEW, null)
        );
    }

    @Test
    @DisplayName("Should reject booking with inactive doctor")
    void shouldRejectInactiveDoctor() {
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        LocalTime slot = LocalTime.of(11, 0);

        ValidationException ex = assertThrows(ValidationException.class, () ->
                appointmentService.bookAppointment(1, 1, 2, tomorrow, slot, VisitType.NEW, null)
        );
        assertTrue(ex.getMessage().contains("inactive"));
    }

    @Test
    @DisplayName("Should correctly resolve consultation fee based on visit type")
    void shouldResolveConsultationFee() {
        BigDecimal newFee = appointmentService.resolveDefaultConsultationFee(1, VisitType.NEW);
        BigDecimal followUpFee = appointmentService.resolveDefaultConsultationFee(1, VisitType.FOLLOW_UP);

        assertEquals(new BigDecimal("600.00"), newFee);
        assertEquals(new BigDecimal("350.00"), followUpFee);
    }

    @Test
    @DisplayName("Should validate appointment status transitions correctly")
    void shouldValidateStatusTransitions() {
        // BOOKED transitions
        assertTrue(AppointmentService.isValidStatusTransition(AppointmentStatus.BOOKED, AppointmentStatus.CHECKED_IN));
        assertTrue(AppointmentService.isValidStatusTransition(AppointmentStatus.BOOKED, AppointmentStatus.CANCELLED));
        assertFalse(AppointmentService.isValidStatusTransition(AppointmentStatus.BOOKED, AppointmentStatus.COMPLETED));

        // CHECKED_IN transitions
        assertTrue(AppointmentService.isValidStatusTransition(AppointmentStatus.CHECKED_IN, AppointmentStatus.IN_CONSULTATION));
        assertTrue(AppointmentService.isValidStatusTransition(AppointmentStatus.CHECKED_IN, AppointmentStatus.CANCELLED));
        assertFalse(AppointmentService.isValidStatusTransition(AppointmentStatus.CHECKED_IN, AppointmentStatus.BOOKED));

        // IN_CONSULTATION transitions
        assertTrue(AppointmentService.isValidStatusTransition(AppointmentStatus.IN_CONSULTATION, AppointmentStatus.COMPLETED));
        assertFalse(AppointmentService.isValidStatusTransition(AppointmentStatus.IN_CONSULTATION, AppointmentStatus.BOOKED));

        // Terminal states cannot transition
        assertFalse(AppointmentService.isValidStatusTransition(AppointmentStatus.COMPLETED, AppointmentStatus.BOOKED));
        assertFalse(AppointmentService.isValidStatusTransition(AppointmentStatus.CANCELLED, AppointmentStatus.BOOKED));
    }

    @Test
    @DisplayName("Should enforce status transition in updateStatus")
    void shouldEnforceStatusTransitionInUpdateStatus() {
        Appointment a = new Appointment();
        a.setAppointmentId(200);
        a.setStatus(AppointmentStatus.COMPLETED);
        stubApptRepo.existingAppointment = a;

        assertThrows(ValidationException.class, () ->
                appointmentService.updateStatus(200, AppointmentStatus.BOOKED)
        );
    }
}
