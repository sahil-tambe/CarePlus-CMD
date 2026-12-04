package com.hms.service;

import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.repository.AppointmentRepository;
import com.hms.repository.AuditRepository;
import com.hms.repository.DoctorRepository;
import com.hms.repository.DoctorScheduleRepository;
import com.hms.security.Permission;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.*;

public class DoctorScheduleService {

    public static final ZoneId HOSPITAL_ZONE = ZoneId.of("Asia/Kolkata");

    private final DoctorScheduleRepository scheduleRepository;
    private final DoctorRepository doctorRepository;
    private final AppointmentRepository appointmentRepository;
    private final AuthService authService;
    private final AuditRepository auditRepository;

    public DoctorScheduleService(
            DoctorScheduleRepository scheduleRepository,
            DoctorRepository doctorRepository,
            AppointmentRepository appointmentRepository,
            AuthService authService,
            AuditRepository auditRepository) {
        this.scheduleRepository = scheduleRepository;
        this.doctorRepository = doctorRepository;
        this.appointmentRepository = appointmentRepository;
        this.authService = authService;
        this.auditRepository = auditRepository;
    }

    public DoctorSchedule createSchedule(DoctorSchedule schedule) {
        User admin = requirePermissionIfConfigured(Permission.MANAGE_DOCTORS);
        int branchId = admin == null ? 1 : admin.getBranchId();

        validateSchedule(schedule);
        doctorRepository.findById(schedule.getDoctorId())
                .orElseThrow(() -> new ValidationException("Doctor not found."));

        List<DoctorSchedule> existing = scheduleRepository.findSchedulesByDoctor(
                branchId, schedule.getDoctorId(), true);
        for (DoctorSchedule other : existing) {
            if (other.getDayOfWeek() == schedule.getDayOfWeek() && schedulesOverlap(schedule, other)) {
                throw new ValidationException(
                        "Schedule overlaps with an existing session on " + schedule.getDayOfWeek()
                                + " (" + other.getStartTime() + "-" + other.getEndTime() + ").");
            }
        }

        schedule.setBranchId(branchId);
        return scheduleRepository.saveSchedule(schedule, admin, auditRepository);
    }

    public List<DoctorSchedule> getSchedulesForDoctor(int doctorId) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_DOCTOR_AVAILABILITY);
        int branchId = actor == null ? 1 : actor.getBranchId();
        return scheduleRepository.findSchedulesByDoctor(branchId, doctorId, false);
    }

    public void deactivateSchedule(int scheduleId) {
        User admin = requirePermissionIfConfigured(Permission.MANAGE_DOCTORS);
        int branchId = admin == null ? 1 : admin.getBranchId();
        if (!scheduleRepository.deactivateSchedule(branchId, scheduleId, admin, auditRepository)) {
            throw new ValidationException("Schedule not found.");
        }
    }

    public DoctorLeave addLeave(DoctorLeave leave) {
        User admin = requirePermissionIfConfigured(Permission.MANAGE_DOCTORS);
        int branchId = admin == null ? 1 : admin.getBranchId();
        if (leave == null || leave.getDoctorId() <= 0) {
            throw new ValidationException("Valid doctor ID is required for leave.");
        }
        if (leave.getLeaveStartDate() == null || leave.getLeaveEndDate() == null) {
            throw new ValidationException("Leave start and end dates are required.");
        }
        if (leave.getLeaveEndDate().isBefore(leave.getLeaveStartDate())) {
            throw new ValidationException("Leave end date cannot be before start date.");
        }
        if (!leave.isFullDay()) {
            if (leave.getStartTime() == null || leave.getEndTime() == null
                    || !leave.getEndTime().isAfter(leave.getStartTime())) {
                throw new ValidationException("Partial-day leave requires valid start and end times.");
            }
        }
        doctorRepository.findById(leave.getDoctorId())
                .orElseThrow(() -> new ValidationException("Doctor not found."));
        leave.setBranchId(branchId);
        return scheduleRepository.saveLeave(leave, admin, auditRepository);
    }

    public void cancelLeave(int leaveId) {
        User admin = requirePermissionIfConfigured(Permission.MANAGE_DOCTORS);
        int branchId = admin == null ? 1 : admin.getBranchId();
        if (!scheduleRepository.cancelLeave(branchId, leaveId, admin, auditRepository)) {
            throw new ValidationException("Active leave record not found.");
        }
    }

    public List<DoctorLeave> getLeavesForDoctor(int doctorId) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_DOCTOR_AVAILABILITY);
        int branchId = actor == null ? 1 : actor.getBranchId();
        return scheduleRepository.findLeavesByDoctor(branchId, doctorId);
    }

    public List<LocalTime> getAvailableSlots(int branchId, int doctorId, LocalDate date) {
        Doctor doctor = doctorRepository.findById(doctorId)
                .orElseThrow(() -> new ValidationException("Doctor not found."));
        if (!doctor.isActive() || !doctor.isAvailableForAppointments()) {
            return Collections.emptyList();
        }

        List<DoctorSchedule> sessions = scheduleRepository.findActiveSchedulesForDate(branchId, doctorId, date);
        if (sessions.isEmpty()) {
            return Collections.emptyList();
        }

        List<DoctorLeave> leaves = scheduleRepository.findActiveLeavesForDate(branchId, doctorId, date);
        for (DoctorLeave leave : leaves) {
            if (leave.isFullDay()) {
                return Collections.emptyList();
            }
        }

        int totalCapacity = sessions.stream().mapToInt(DoctorSchedule::getMaxAppointments).sum();
        int bookedCount = scheduleRepository.countBookedAppointmentsForDate(branchId, doctorId, date);
        if (bookedCount >= totalCapacity) {
            return Collections.emptyList();
        }

        Set<LocalTime> bookedSlots = new HashSet<>(
                scheduleRepository.findBookedSlotsForDate(branchId, doctorId, date));
        List<LocalTime> available = new ArrayList<>();

        for (DoctorSchedule session : sessions) {
            LocalTime cursor = session.getStartTime();
            while (!cursor.plusMinutes(session.getSlotDurationMinutes()).isAfter(session.getEndTime())) {
                boolean inBreak = session.getBreakStart() != null && session.getBreakEnd() != null
                        && !cursor.isBefore(session.getBreakStart()) && cursor.isBefore(session.getBreakEnd());
                boolean inPartialLeave = isWithinPartialLeave(cursor, leaves);
                if (!inBreak && !inPartialLeave && !bookedSlots.contains(cursor)) {
                    available.add(cursor);
                }
                cursor = cursor.plusMinutes(session.getSlotDurationMinutes());
            }
        }
        return available;
    }

    public void validateSlotForBooking(int branchId, int doctorId, LocalDate date, LocalTime slotTime) {
        Doctor doctor = doctorRepository.findById(doctorId)
                .orElseThrow(() -> new ValidationException("Doctor not found."));
        if (!doctor.isActive() || !doctor.isAvailableForAppointments()) {
            throw new ValidationException("Doctor " + doctor.getFullName() + " is not available for appointments.");
        }

        List<DoctorLeave> leaves = scheduleRepository.findActiveLeavesForDate(branchId, doctorId, date);
        for (DoctorLeave leave : leaves) {
            if (leave.isFullDay()) {
                throw new ValidationException("Doctor " + doctor.getFullName() + " is on leave on " + date + ".");
            }
            if (leave.getStartTime() != null && leave.getEndTime() != null
                    && !slotTime.isBefore(leave.getStartTime()) && slotTime.isBefore(leave.getEndTime())) {
                throw new ValidationException(
                        "Doctor " + doctor.getFullName() + " is on partial leave at " + slotTime + ".");
            }
        }

        List<DoctorSchedule> sessions = scheduleRepository.findActiveSchedulesForDate(branchId, doctorId, date);
        if (!sessions.isEmpty()) {
            boolean fitsSession = false;
            for (DoctorSchedule s : sessions) {
                boolean withinWindow = !slotTime.isBefore(s.getStartTime()) && slotTime.isBefore(s.getEndTime());
                boolean inBreak = s.getBreakStart() != null && s.getBreakEnd() != null
                        && !slotTime.isBefore(s.getBreakStart()) && slotTime.isBefore(s.getBreakEnd());
                if (withinWindow && !inBreak) {
                    fitsSession = true;
                    break;
                }
            }
            if (!fitsSession) {
                throw new ValidationException(
                        "Requested slot " + slotTime + " is outside doctor's scheduled working hours.");
            }
            int totalCapacity = sessions.stream().mapToInt(DoctorSchedule::getMaxAppointments).sum();
            int booked = scheduleRepository.countBookedAppointmentsForDate(branchId, doctorId, date);
            if (booked >= totalCapacity) {
                throw new ValidationException(
                        "Doctor's appointment capacity (" + totalCapacity + ") is full for " + date + ".");
            }
        }
    }

    public List<Appointment> getDoctorAppointments(int branchId, int doctorId, LocalDate date) {
        User actor = requirePermissionIfConfigured(Permission.VIEW_DOCTOR_DASHBOARD);
        if (actor != null && actor.getRole() == Role.DOCTOR) {
            Doctor own = doctorRepository.findByUserId(branchId, actor.getUserId())
                    .orElseThrow(() -> new ValidationException("No doctor profile linked to your account."));
            if (own.getDoctorId() != doctorId) {
                throw new ValidationException("Doctors may only view their own appointments.");
            }
        }
        return appointmentRepository.findByDateAndDoctor(branchId, doctorId, date);
    }

    public List<Appointment> getAffectedAppointmentsForLeave(int branchId, int doctorId, LocalDate start, LocalDate end) {
        List<Appointment> affected = new ArrayList<>();
        LocalDate d = start;
        while (!d.isAfter(end)) {
            for (Appointment a : appointmentRepository.findByDateAndDoctor(branchId, doctorId, d)) {
                if (a.getStatus() != AppointmentStatus.CANCELLED && a.getStatus() != AppointmentStatus.COMPLETED) {
                    affected.add(a);
                }
            }
            d = d.plusDays(1);
        }
        return affected;
    }

    private void validateSchedule(DoctorSchedule s) {
        if (s == null || s.getDoctorId() <= 0) {
            throw new ValidationException("Valid doctor ID is required.");
        }
        if (s.getDayOfWeek() == null) {
            throw new ValidationException("Day of week is required.");
        }
        if (s.getStartTime() == null || s.getEndTime() == null || !s.getEndTime().isAfter(s.getStartTime())) {
            throw new ValidationException("Schedule end time must be after start time.");
        }
        if (s.getSlotDurationMinutes() < 5 || s.getSlotDurationMinutes() > 120) {
            throw new ValidationException("Appointment duration must be between 5 and 120 minutes.");
        }
        if (s.getMaxAppointments() < 1 || s.getMaxAppointments() > 200) {
            throw new ValidationException("Maximum appointments must be between 1 and 200.");
        }
        if (s.getBreakStart() != null || s.getBreakEnd() != null) {
            if (s.getBreakStart() == null || s.getBreakEnd() == null
                    || !s.getBreakEnd().isAfter(s.getBreakStart())
                    || s.getBreakStart().isBefore(s.getStartTime())
                    || s.getBreakEnd().isAfter(s.getEndTime())) {
                throw new ValidationException("Break period must fall within the session start and end times.");
            }
        }
        if (s.getEffectiveFrom() != null && s.getEffectiveTo() != null
                && s.getEffectiveTo().isBefore(s.getEffectiveFrom())) {
            throw new ValidationException("Schedule effective end date cannot be before start date.");
        }
    }

    private boolean schedulesOverlap(DoctorSchedule a, DoctorSchedule b) {
        boolean timeOverlaps = a.getStartTime().isBefore(b.getEndTime())
                && b.getStartTime().isBefore(a.getEndTime());
        if (!timeOverlaps) {
            return false;
        }
        LocalDate aStart = a.getEffectiveFrom() == null ? LocalDate.MIN : a.getEffectiveFrom();
        LocalDate aEnd = a.getEffectiveTo() == null ? LocalDate.MAX : a.getEffectiveTo();
        LocalDate bStart = b.getEffectiveFrom() == null ? LocalDate.MIN : b.getEffectiveFrom();
        LocalDate bEnd = b.getEffectiveTo() == null ? LocalDate.MAX : b.getEffectiveTo();
        return !aStart.isAfter(bEnd) && !bStart.isAfter(aEnd);
    }

    private boolean isWithinPartialLeave(LocalTime slot, List<DoctorLeave> leaves) {
        for (DoctorLeave leave : leaves) {
            if (!leave.isFullDay() && leave.getStartTime() != null && leave.getEndTime() != null) {
                if (!slot.isBefore(leave.getStartTime()) && slot.isBefore(leave.getEndTime())) {
                    return true;
                }
            }
        }
        return false;
    }

    private User requirePermissionIfConfigured(Permission permission) {
        if (authService == null) {
            return null;
        }
        authService.requirePermission(permission);
        return authService.getCurrentUser();
    }
}
