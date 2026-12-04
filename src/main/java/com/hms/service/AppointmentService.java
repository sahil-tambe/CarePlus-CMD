package com.hms.service;

import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AppointmentRepository;
import com.hms.repository.DoctorRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public class AppointmentService {
    private final AppointmentRepository appointmentRepository;
    private final DoctorRepository doctorRepository;
    private final DoctorScheduleService scheduleService;

    public AppointmentService(AppointmentRepository appointmentRepository, DoctorRepository doctorRepository) {
        this(appointmentRepository, doctorRepository, null);
    }

    public AppointmentService(
            AppointmentRepository appointmentRepository,
            DoctorRepository doctorRepository,
            DoctorScheduleService scheduleService) {
        this.appointmentRepository = appointmentRepository;
        this.doctorRepository = doctorRepository;
        this.scheduleService = scheduleService;
    }

    public Appointment bookAppointment(int branchId, int patientId, int doctorId,
            LocalDate date, LocalTime slotTime,
            VisitType visitType, String complaint) {
        if (date == null) {
            throw new ValidationException("Appointment date cannot be null.");
        }
        if (date.isBefore(LocalDate.now())) {
            throw new ValidationException("Appointment date cannot be in the past.");
        }
        if (slotTime == null) {
            throw new ValidationException("Appointment slot time is required.");
        }
        // Clinic OPD Hours: 08:00 to 21:00
        if (slotTime.isBefore(LocalTime.of(8, 0)) || slotTime.isAfter(LocalTime.of(21, 0))) {
            throw new ValidationException("Appointment slot time must be within clinic hours (08:00 to 21:00).");
        }

        Doctor doctor = doctorRepository.findById(doctorId)
                .orElseThrow(() -> new ResourceNotFoundException("Doctor not found with ID: " + doctorId));

        if (!doctor.isActive()) {
            throw new ValidationException("Doctor " + doctor.getFullName() + " is currently inactive.");
        }

        if (scheduleService != null) {
            scheduleService.validateSlotForBooking(branchId, doctorId, date, slotTime);
        }

        VisitType resolvedVisitType = visitType == null ? VisitType.NEW : visitType;
        BigDecimal feeSnapshot = (resolvedVisitType == VisitType.FOLLOW_UP)
                ? doctor.getFollowupFee()
                : doctor.getNewVisitFee();

        Appointment appt = new Appointment();
        appt.setBranchId(branchId);
        appt.setPatientId(patientId);
        appt.setDoctorId(doctor.getDoctorId());
        appt.setAppointmentDate(date);
        appt.setSlotTime(slotTime);
        appt.setVisitType(resolvedVisitType);
        appt.setChiefComplaint(complaint == null ? "" : complaint.trim());
        appt.setStatus(AppointmentStatus.BOOKED);
        appt.setConsultationFee(feeSnapshot);

        return appointmentRepository.save(appt);
    }

    public BigDecimal resolveDefaultConsultationFee(int doctorId, VisitType visitType) {
        Doctor doctor = doctorRepository.findById(doctorId)
                .orElseThrow(() -> new ResourceNotFoundException("Doctor not found with ID: " + doctorId));
        return (visitType == VisitType.FOLLOW_UP) ? doctor.getFollowupFee() : doctor.getNewVisitFee();
    }

    public List<Appointment> getQueueForDate(int branchId, LocalDate date) {
        return appointmentRepository.findByDate(branchId, date);
    }

    public List<Appointment> getDoctorQueueForDate(int branchId, int doctorId, LocalDate date) {
        return appointmentRepository.findByDateAndDoctor(branchId, doctorId, date);
    }

    public void updateStatus(int appointmentId, AppointmentStatus targetStatus) {
        if (targetStatus == null) {
            throw new ValidationException("Appointment status cannot be null.");
        }
        Appointment current = appointmentRepository.findById(appointmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment not found with ID: " + appointmentId));

        if (!isValidStatusTransition(current.getStatus(), targetStatus)) {
            throw new ValidationException("Invalid status transition from " + current.getStatus() + " to " + targetStatus);
        }
        appointmentRepository.updateStatus(appointmentId, targetStatus);
    }

    public static boolean isValidStatusTransition(AppointmentStatus current, AppointmentStatus target) {
        if (current == null || target == null) {
            return false;
        }
        if (current == target) {
            return true;
        }
        return switch (current) {
            case BOOKED -> target == AppointmentStatus.CHECKED_IN || target == AppointmentStatus.CANCELLED;
            case CHECKED_IN -> target == AppointmentStatus.IN_CONSULTATION || target == AppointmentStatus.CANCELLED;
            case IN_CONSULTATION -> target == AppointmentStatus.COMPLETED;
            case COMPLETED, CANCELLED -> false;
        };
    }
}
