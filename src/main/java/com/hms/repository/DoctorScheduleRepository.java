package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.model.*;

import java.sql.*;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

public class DoctorScheduleRepository {

    public List<DoctorSchedule> findSchedulesByDoctor(int branchId, int doctorId, boolean activeOnly) {
        String sql = """
                SELECT * FROM doctor_schedules
                WHERE branch_id = ? AND doctor_id = ?
                  AND (? = FALSE OR is_active = TRUE)
                ORDER BY day_of_week, start_time
                """;
        List<DoctorSchedule> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, doctorId);
            ps.setBoolean(3, activeOnly);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapSchedule(rs));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to fetch doctor schedules.", e);
        }
    }

    public List<DoctorSchedule> findActiveSchedulesForDate(int branchId, int doctorId, LocalDate date) {
        String sql = """
                SELECT * FROM doctor_schedules
                WHERE branch_id = ? AND doctor_id = ? AND day_of_week = ? AND is_active = TRUE
                  AND (effective_from IS NULL OR effective_from <= ?)
                  AND (effective_to IS NULL OR effective_to >= ?)
                ORDER BY start_time
                """;
        List<DoctorSchedule> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, doctorId);
            ps.setString(3, date.getDayOfWeek().name());
            ps.setDate(4, Date.valueOf(date));
            ps.setDate(5, Date.valueOf(date));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapSchedule(rs));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load active schedules for date.", e);
        }
    }

    public DoctorSchedule saveSchedule(DoctorSchedule schedule, User admin, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO doctor_schedules (
                    branch_id, doctor_id, day_of_week, start_time, end_time,
                    slot_duration_minutes, max_appointments, break_start, break_end,
                    effective_from, effective_to, is_active, created_at, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                RETURNING schedule_id, created_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, schedule.getBranchId());
                    ps.setInt(2, schedule.getDoctorId());
                    ps.setString(3, schedule.getDayOfWeek().name());
                    ps.setTime(4, Time.valueOf(schedule.getStartTime()));
                    ps.setTime(5, Time.valueOf(schedule.getEndTime()));
                    ps.setInt(6, schedule.getSlotDurationMinutes());
                    ps.setInt(7, schedule.getMaxAppointments());
                    if (schedule.getBreakStart() == null) {
                        ps.setNull(8, Types.TIME);
                        ps.setNull(9, Types.TIME);
                    } else {
                        ps.setTime(8, Time.valueOf(schedule.getBreakStart()));
                        ps.setTime(9, Time.valueOf(schedule.getBreakEnd()));
                    }
                    if (schedule.getEffectiveFrom() == null) {
                        ps.setNull(10, Types.DATE);
                    } else {
                        ps.setDate(10, Date.valueOf(schedule.getEffectiveFrom()));
                    }
                    if (schedule.getEffectiveTo() == null) {
                        ps.setNull(11, Types.DATE);
                    } else {
                        ps.setDate(11, Date.valueOf(schedule.getEffectiveTo()));
                    }
                    ps.setBoolean(12, schedule.isActive());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            schedule.setScheduleId(rs.getInt("schedule_id"));
                            schedule.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                            schedule.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }
                if (admin != null && auditRepo != null) {
                    auditRepo.insert(conn, admin.getBranchId(), admin.getUserId(), admin.getUsername(),
                            AuditAction.DOCTOR_SCHEDULE_SAVED.name(), "DOCTOR",
                            String.valueOf(schedule.getDoctorId()), AuditOutcome.SUCCESS,
                            "day=" + schedule.getDayOfWeek());
                }
                conn.commit();
                return schedule;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to save doctor schedule.", e);
        }
    }

    public boolean deactivateSchedule(int branchId, int scheduleId, User admin, AuditRepository auditRepo) {
        String sql = """
                UPDATE doctor_schedules
                SET is_active = FALSE, updated_at = CURRENT_TIMESTAMP
                WHERE branch_id = ? AND schedule_id = ?
                RETURNING doctor_id
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Integer doctorId = null;
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, scheduleId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            doctorId = rs.getInt("doctor_id");
                        }
                    }
                }
                if (doctorId == null) {
                    conn.rollback();
                    return false;
                }
                if (admin != null && auditRepo != null) {
                    auditRepo.insert(conn, admin.getBranchId(), admin.getUserId(), admin.getUsername(),
                            AuditAction.DOCTOR_SCHEDULE_SAVED.name(), "DOCTOR",
                            String.valueOf(doctorId), AuditOutcome.SUCCESS,
                            "deactivatedScheduleId=" + scheduleId);
                }
                conn.commit();
                return true;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to deactivate doctor schedule.", e);
        }
    }

    public List<DoctorLeave> findActiveLeavesForDate(int branchId, int doctorId, LocalDate date) {
        String sql = """
                SELECT * FROM doctor_leaves
                WHERE branch_id = ? AND doctor_id = ? AND status = 'ACTIVE'
                  AND leave_start_date <= ? AND leave_end_date >= ?
                ORDER BY leave_start_date, start_time
                """;
        List<DoctorLeave> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, doctorId);
            ps.setDate(3, Date.valueOf(date));
            ps.setDate(4, Date.valueOf(date));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapLeave(rs));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to fetch doctor leaves for date.", e);
        }
    }

    public List<DoctorLeave> findLeavesByDoctor(int branchId, int doctorId) {
        String sql = """
                SELECT * FROM doctor_leaves
                WHERE branch_id = ? AND doctor_id = ?
                ORDER BY leave_start_date DESC, leave_id DESC
                LIMIT 30
                """;
        List<DoctorLeave> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, doctorId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapLeave(rs));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to fetch doctor leaves.", e);
        }
    }

    public DoctorLeave saveLeave(DoctorLeave leave, User admin, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO doctor_leaves (
                    branch_id, doctor_id, leave_start_date, leave_end_date,
                    full_day, start_time, end_time, status, created_by, created_at, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                RETURNING leave_id, created_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, leave.getBranchId());
                    ps.setInt(2, leave.getDoctorId());
                    ps.setDate(3, Date.valueOf(leave.getLeaveStartDate()));
                    ps.setDate(4, Date.valueOf(leave.getLeaveEndDate()));
                    ps.setBoolean(5, leave.isFullDay());
                    if (leave.isFullDay() || leave.getStartTime() == null) {
                        ps.setNull(6, Types.TIME);
                        ps.setNull(7, Types.TIME);
                    } else {
                        ps.setTime(6, Time.valueOf(leave.getStartTime()));
                        ps.setTime(7, Time.valueOf(leave.getEndTime()));
                    }
                    if (admin == null) {
                        ps.setNull(8, Types.INTEGER);
                    } else {
                        ps.setInt(8, admin.getUserId());
                    }
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            leave.setLeaveId(rs.getInt("leave_id"));
                            leave.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                            leave.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }
                if (admin != null && auditRepo != null) {
                    auditRepo.insert(conn, admin.getBranchId(), admin.getUserId(), admin.getUsername(),
                            AuditAction.DOCTOR_LEAVE_UPDATED.name(), "DOCTOR",
                            String.valueOf(leave.getDoctorId()), AuditOutcome.SUCCESS,
                            "from=" + leave.getLeaveStartDate() + ",to=" + leave.getLeaveEndDate());
                }
                conn.commit();
                return leave;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to record doctor leave.", e);
        }
    }

    public boolean cancelLeave(int branchId, int leaveId, User admin, AuditRepository auditRepo) {
        String sql = """
                UPDATE doctor_leaves
                SET status = 'CANCELLED', updated_at = CURRENT_TIMESTAMP
                WHERE branch_id = ? AND leave_id = ? AND status = 'ACTIVE'
                RETURNING doctor_id
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Integer doctorId = null;
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, leaveId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            doctorId = rs.getInt("doctor_id");
                        }
                    }
                }
                if (doctorId == null) {
                    conn.rollback();
                    return false;
                }
                if (admin != null && auditRepo != null) {
                    auditRepo.insert(conn, admin.getBranchId(), admin.getUserId(), admin.getUsername(),
                            AuditAction.DOCTOR_LEAVE_UPDATED.name(), "DOCTOR",
                            String.valueOf(doctorId), AuditOutcome.SUCCESS,
                            "cancelledLeaveId=" + leaveId);
                }
                conn.commit();
                return true;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to cancel doctor leave.", e);
        }
    }

    public int countBookedAppointmentsForDate(int branchId, int doctorId, LocalDate date) {
        String sql = """
                SELECT COUNT(*) FROM appointments
                WHERE branch_id = ? AND doctor_id = ? AND appointment_date = ?
                  AND status <> 'CANCELLED'
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, doctorId);
            ps.setDate(3, Date.valueOf(date));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to count booked appointments.", e);
        }
    }

    public List<LocalTime> findBookedSlotsForDate(int branchId, int doctorId, LocalDate date) {
        String sql = """
                SELECT slot_time FROM appointments
                WHERE branch_id = ? AND doctor_id = ? AND appointment_date = ?
                  AND status <> 'CANCELLED'
                ORDER BY slot_time
                """;
        List<LocalTime> slots = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, doctorId);
            ps.setDate(3, Date.valueOf(date));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    slots.add(rs.getTime("slot_time").toLocalTime());
                }
            }
            return slots;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to fetch booked appointment slots.", e);
        }
    }

    private DoctorSchedule mapSchedule(ResultSet rs) throws SQLException {
        DoctorSchedule s = new DoctorSchedule();
        s.setScheduleId(rs.getInt("schedule_id"));
        s.setBranchId(rs.getInt("branch_id"));
        s.setDoctorId(rs.getInt("doctor_id"));
        s.setDayOfWeek(DayOfWeek.valueOf(rs.getString("day_of_week")));
        s.setStartTime(rs.getTime("start_time").toLocalTime());
        s.setEndTime(rs.getTime("end_time").toLocalTime());
        s.setSlotDurationMinutes(rs.getInt("slot_duration_minutes"));
        s.setMaxAppointments(rs.getInt("max_appointments"));
        Time bStart = rs.getTime("break_start");
        Time bEnd = rs.getTime("break_end");
        if (bStart != null && bEnd != null) {
            s.setBreakStart(bStart.toLocalTime());
            s.setBreakEnd(bEnd.toLocalTime());
        }
        Date effFrom = rs.getDate("effective_from");
        if (effFrom != null) s.setEffectiveFrom(effFrom.toLocalDate());
        Date effTo = rs.getDate("effective_to");
        if (effTo != null) s.setEffectiveTo(effTo.toLocalDate());
        s.setActive(rs.getBoolean("is_active"));
        s.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        s.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return s;
    }

    private DoctorLeave mapLeave(ResultSet rs) throws SQLException {
        DoctorLeave l = new DoctorLeave();
        l.setLeaveId(rs.getInt("leave_id"));
        l.setBranchId(rs.getInt("branch_id"));
        l.setDoctorId(rs.getInt("doctor_id"));
        l.setLeaveStartDate(rs.getDate("leave_start_date").toLocalDate());
        l.setLeaveEndDate(rs.getDate("leave_end_date").toLocalDate());
        l.setFullDay(rs.getBoolean("full_day"));
        Time sTime = rs.getTime("start_time");
        Time eTime = rs.getTime("end_time");
        if (sTime != null && eTime != null) {
            l.setStartTime(sTime.toLocalTime());
            l.setEndTime(eTime.toLocalTime());
        }
        l.setStatus(rs.getString("status"));
        l.setCreatedBy(rs.getObject("created_by", Integer.class));
        l.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        l.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return l;
    }
}
