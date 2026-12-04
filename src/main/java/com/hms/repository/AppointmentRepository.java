package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ValidationException;
import com.hms.model.Appointment;
import com.hms.model.AppointmentStatus;
import com.hms.model.VisitType;

import java.sql.*;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class AppointmentRepository {

    public boolean isSlotTaken(int doctorId, LocalDate date, LocalTime slotTime) {
        String sql = """
                SELECT 1 FROM appointments
                WHERE doctor_id = ? AND appointment_date = ? AND slot_time = ?
                  AND status <> 'CANCELLED'
                LIMIT 1
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, doctorId);
            ps.setDate(2, Date.valueOf(date));
            ps.setTime(3, Time.valueOf(slotTime));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to check slot availability.", e);
        }
    }

    public int nextDailyToken(Connection conn, int doctorId, LocalDate date) throws SQLException {
        String sql = """
                SELECT COALESCE(MAX(token_no), 0) + 1
                FROM appointments
                WHERE doctor_id = ? AND appointment_date = ?
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, doctorId);
            ps.setDate(2, Date.valueOf(date));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 1;
            }
        }
    }

    public Appointment save(Appointment appt) {
        String insertSql = """
                INSERT INTO appointments
                    (branch_id, patient_id, doctor_id, appointment_date, slot_time, token_no, visit_type, chief_complaint, status, consultation_fee)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING appointment_id
                """;

        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Acquire transaction advisory lock for this doctor and date to serialize slot booking and daily token assignment
                String lockSql = "SELECT pg_advisory_xact_lock(hashtext(?))";
                try (PreparedStatement lockPs = conn.prepareStatement(lockSql)) {
                    lockPs.setString(1, "doctor_booking_" + appt.getDoctorId() + "_" + appt.getAppointmentDate());
                    lockPs.execute();
                }

                try (PreparedStatement guard = conn.prepareStatement("SELECT 1 FROM patients p JOIN doctors d ON d.branch_id=p.branch_id WHERE p.patient_id=? AND d.doctor_id=? AND d.is_active AND p.branch_id=1")) {
                    guard.setInt(1, appt.getPatientId()); guard.setInt(2, appt.getDoctorId());
                    try (ResultSet rs = guard.executeQuery()) { if (!rs.next() || appt.getBranchId()!=1) throw new ValidationException("Invalid patient or doctor for this branch."); }
                }

                // Enforce schedule capacity atomically inside advisory lock if schedules are configured
                String capSql = """
                        SELECT COALESCE(SUM(max_appointments), 0) AS total_cap
                        FROM doctor_schedules
                        WHERE branch_id = ? AND doctor_id = ? AND day_of_week = ? AND is_active = TRUE
                          AND (effective_from IS NULL OR effective_from <= ?)
                          AND (effective_to IS NULL OR effective_to >= ?)
                        """;
                int totalCap = 0;
                try (PreparedStatement capPs = conn.prepareStatement(capSql)) {
                    capPs.setInt(1, appt.getBranchId());
                    capPs.setInt(2, appt.getDoctorId());
                    capPs.setString(3, appt.getAppointmentDate().getDayOfWeek().name());
                    capPs.setDate(4, Date.valueOf(appt.getAppointmentDate()));
                    capPs.setDate(5, Date.valueOf(appt.getAppointmentDate()));
                    try (ResultSet rs = capPs.executeQuery()) {
                        if (rs.next()) {
                            totalCap = rs.getInt("total_cap");
                        }
                    }
                }
                if (totalCap > 0) {
                    String countSql = """
                            SELECT COUNT(*) FROM appointments
                            WHERE branch_id = ? AND doctor_id = ? AND appointment_date = ? AND status <> 'CANCELLED'
                            """;
                    try (PreparedStatement cntPs = conn.prepareStatement(countSql)) {
                        cntPs.setInt(1, appt.getBranchId());
                        cntPs.setInt(2, appt.getDoctorId());
                        cntPs.setDate(3, Date.valueOf(appt.getAppointmentDate()));
                        try (ResultSet rs = cntPs.executeQuery()) {
                            if (rs.next() && rs.getInt(1) >= totalCap) {
                                throw new ValidationException(
                                        "Doctor's appointment capacity (" + totalCap + ") is full for " + appt.getAppointmentDate());
                            }
                        }
                    }
                }

                // Check slot within transaction
                String checkSql = """
                        SELECT 1 FROM appointments
                        WHERE doctor_id = ? AND appointment_date = ? AND slot_time = ?
                          AND status <> 'CANCELLED'
                        """;
                try (PreparedStatement checkPs = conn.prepareStatement(checkSql)) {
                    checkPs.setInt(1, appt.getDoctorId());
                    checkPs.setDate(2, Date.valueOf(appt.getAppointmentDate()));
                    checkPs.setTime(3, Time.valueOf(appt.getSlotTime()));
                    try (ResultSet rs = checkPs.executeQuery()) {
                        if (rs.next()) {
                            throw new ValidationException("Slot already booked for this doctor at " + appt.getSlotTime()
                                    + " on " + appt.getAppointmentDate());
                        }
                    }
                }

                if (appt.getTokenNo() <= 0) {
                    appt.setTokenNo(nextDailyToken(conn, appt.getDoctorId(), appt.getAppointmentDate()));
                }
                if (appt.getStatus() == null) {
                    appt.setStatus(AppointmentStatus.BOOKED);
                }

                try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                    ps.setInt(1, appt.getBranchId());
                    ps.setInt(2, appt.getPatientId());
                    ps.setInt(3, appt.getDoctorId());
                    ps.setDate(4, Date.valueOf(appt.getAppointmentDate()));
                    ps.setTime(5, Time.valueOf(appt.getSlotTime()));
                    ps.setInt(6, appt.getTokenNo());
                    ps.setString(7, appt.getVisitType().name());
                    ps.setString(8, appt.getChiefComplaint());
                    ps.setString(9, appt.getStatus().name());
                    if (appt.getConsultationFee() == null) {
                        ps.setNull(10, Types.DECIMAL);
                    } else {
                        ps.setBigDecimal(10, appt.getConsultationFee());
                    }

                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            appt.setAppointmentId(rs.getInt("appointment_id"));
                        }
                    }
                }

                conn.commit();
                return appt;
            } catch (SQLException e) {
                conn.rollback();
                if (e.getSQLState() != null && e.getSQLState().equals("23505")) {
                    throw new ValidationException("Conflict: This appointment slot was just taken by another patient.");
                }
                throw new DatabaseException("Failed to book appointment.", e);
            } catch (ValidationException ve) {
                conn.rollback();
                throw ve;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Database error during appointment booking.", e);
        }
    }

    public List<Appointment> findByDateAndDoctor(int branchId, int doctorId, LocalDate date) {
        String sql = """
                SELECT * FROM appointments
                WHERE branch_id = ? AND doctor_id = ? AND appointment_date = ?
                ORDER BY token_no ASC
                """;
        List<Appointment> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, doctorId);
            ps.setDate(3, Date.valueOf(date));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load appointments for doctor " + doctorId + " on " + date, e);
        }
    }

    public List<Appointment> findByDate(int branchId, LocalDate date) {
        String sql = """
                SELECT * FROM appointments
                WHERE branch_id = ? AND appointment_date = ?
                ORDER BY token_no ASC
                """;
        List<Appointment> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setDate(2, Date.valueOf(date));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load appointments for " + date, e);
        }
    }

    public Optional<Appointment> findById(int appointmentId) {
        String sql = "SELECT * FROM appointments WHERE appointment_id = ? AND branch_id = 1";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, appointmentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to find appointment ID " + appointmentId, e);
        }
    }

    public void updateStatus(int appointmentId, AppointmentStatus status) {
        String sql = "UPDATE appointments SET status = ? WHERE appointment_id = ? AND branch_id = 1 AND (status = ? OR (status = 'BOOKED' AND ? IN ('CHECKED_IN','CANCELLED')) OR (status = 'CHECKED_IN' AND ? IN ('IN_CONSULTATION','CANCELLED')) OR (status = 'IN_CONSULTATION' AND ? = 'COMPLETED'))";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status.name());
            ps.setInt(2, appointmentId);
            for (int i = 3; i <= 6; i++) ps.setString(i, status.name());
            int rows = ps.executeUpdate();
            if (rows == 0) {
                throw new ValidationException("Appointment ID " + appointmentId + " not found or status changed concurrently.");
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to update appointment status.", e);
        }
    }

    private Appointment mapRow(ResultSet rs) throws SQLException {
        Appointment a = new Appointment();
        a.setAppointmentId(rs.getInt("appointment_id"));
        a.setBranchId(rs.getInt("branch_id"));
        a.setPatientId(rs.getInt("patient_id"));
        a.setDoctorId(rs.getInt("doctor_id"));
        a.setAppointmentDate(rs.getDate("appointment_date").toLocalDate());
        a.setSlotTime(rs.getTime("slot_time").toLocalTime());
        a.setTokenNo(rs.getInt("token_no"));
        a.setVisitType(VisitType.valueOf(rs.getString("visit_type")));
        a.setChiefComplaint(rs.getString("chief_complaint"));
        a.setStatus(AppointmentStatus.valueOf(rs.getString("status")));
        a.setConsultationFee(rs.getBigDecimal("consultation_fee"));
        return a;
    }
}
