package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.model.AuditAction;
import com.hms.model.AuditOutcome;
import com.hms.model.Doctor;
import com.hms.model.User;

import java.math.BigDecimal;
import java.sql.*;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class DoctorRepository {

    private static final String SELECT_DOCTOR_JOIN = """
            SELECT d.*, dep.name AS department_name
            FROM doctors d
            LEFT JOIN departments dep ON d.department_id = dep.department_id
            """;

    public List<Doctor> findAllActive(int branchId) {
        String sql = SELECT_DOCTOR_JOIN + """
                WHERE d.branch_id = ? AND d.is_active = TRUE
                ORDER BY d.doctor_id
                """;
        List<Doctor> doctors = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    doctors.add(mapRow(rs));
                }
            }
            return doctors;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to fetch doctors for branch " + branchId, e);
        }
    }

    public List<Doctor> findAll(int branchId) {
        String sql = SELECT_DOCTOR_JOIN + """
                WHERE d.branch_id = ?
                ORDER BY d.doctor_id
                """;
        List<Doctor> doctors = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    doctors.add(mapRow(rs));
                }
            }
            return doctors;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to fetch all doctors.", e);
        }
    }

    public List<Doctor> search(int branchId, String keyword) {
        String trimmed = keyword.trim();
        String pattern = "%" + trimmed + "%";
        Integer exactId = trimmed.matches("^\\d+$") ? Integer.parseInt(trimmed) : null;
        String sql = SELECT_DOCTOR_JOIN + """
                WHERE d.branch_id = ?
                  AND (
                        (? IS NOT NULL AND d.doctor_id = ?)
                     OR LOWER(d.full_name) LIKE LOWER(?)
                     OR LOWER(d.specialization) LIKE LOWER(?)
                     OR LOWER(COALESCE(dep.name, '')) LIKE LOWER(?)
                  )
                ORDER BY d.doctor_id
                LIMIT 50
                """;
        List<Doctor> doctors = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            if (exactId == null) {
                ps.setNull(2, Types.INTEGER);
                ps.setNull(3, Types.INTEGER);
            } else {
                ps.setInt(2, exactId);
                ps.setInt(3, exactId);
            }
            ps.setString(4, pattern);
            ps.setString(5, pattern);
            ps.setString(6, pattern);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    doctors.add(mapRow(rs));
                }
            }
            return doctors;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to search doctors.", e);
        }
    }

    public Optional<Doctor> findById(int doctorId) {
        String sql = SELECT_DOCTOR_JOIN + " WHERE d.doctor_id = ? AND d.branch_id = 1";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, doctorId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to find doctor ID " + doctorId, e);
        }
    }

    public Optional<Doctor> findByUserId(int branchId, int userId) {
        String sql = SELECT_DOCTOR_JOIN + " WHERE d.branch_id = ? AND d.user_id = ?";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to find doctor for user ID " + userId, e);
        }
    }

    public boolean existsMedicalRegistration(
            int branchId, String council, String regNo, Integer excludeDoctorId) {
        String sql = """
                SELECT 1 FROM doctors
                WHERE branch_id = ?
                  AND UPPER(registration_council) = UPPER(?)
                  AND UPPER(registration_no) = UPPER(?)
                  AND (? IS NULL OR doctor_id <> ?)
                LIMIT 1
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setString(2, council);
            ps.setString(3, regNo);
            if (excludeDoctorId == null) {
                ps.setNull(4, Types.INTEGER);
                ps.setNull(5, Types.INTEGER);
            } else {
                ps.setInt(4, excludeDoctorId);
                ps.setInt(5, excludeDoctorId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to check medical registration uniqueness.", e);
        }
    }

    public Doctor registerDoctorAtomically(
            int branchId,
            String username,
            String passwordHash,
            Doctor doctor,
            User admin,
            AuditRepository auditRepo) {
        String userSql = """
                INSERT INTO users (
                    branch_id, username, full_name, role, password_hash,
                    is_active, must_change_password, created_at, updated_at
                )
                VALUES (?, ?, ?, 'DOCTOR', ?, TRUE, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                RETURNING user_id
                """;
        String doctorSql = """
                INSERT INTO doctors (
                    branch_id, user_id, full_name, specialization, qualification,
                    new_visit_fee, followup_fee, room_no, is_active, department_id,
                    registration_no, registration_council, experience_years, contact_phone,
                    email, employment_type, available_for_appointments, created_at, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, TRUE, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                RETURNING doctor_id, created_at, updated_at
                """;

        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int userId;
                try (PreparedStatement ps = conn.prepareStatement(userSql)) {
                    ps.setInt(1, branchId);
                    ps.setString(2, username);
                    ps.setString(3, doctor.getFullName());
                    ps.setString(4, passwordHash);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new SQLException("Failed to create doctor user account.");
                        }
                        userId = rs.getInt("user_id");
                    }
                }
                doctor.setUserId(userId);
                doctor.setBranchId(branchId);

                try (PreparedStatement ps = conn.prepareStatement(doctorSql)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, userId);
                    ps.setString(3, doctor.getFullName());
                    ps.setString(4, doctor.getSpecialization());
                    setNullableString(ps, 5, doctor.getQualification());
                    ps.setBigDecimal(6, doctor.getNewVisitFee());
                    ps.setBigDecimal(7, doctor.getFollowupFee());
                    setNullableString(ps, 8, doctor.getRoomNo());
                    setNullableInt(ps, 9, doctor.getDepartmentId());
                    setNullableString(ps, 10, doctor.getRegistrationNo());
                    setNullableString(ps, 11, doctor.getRegistrationCouncil());
                    ps.setInt(12, doctor.getExperienceYears());
                    setNullableString(ps, 13, doctor.getContactPhone());
                    setNullableString(ps, 14, doctor.getEmail());
                    ps.setString(15, doctor.getEmploymentType());
                    ps.setBoolean(16, doctor.isAvailableForAppointments());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            doctor.setDoctorId(rs.getInt("doctor_id"));
                            doctor.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                            doctor.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }

                if (admin != null && auditRepo != null) {
                    auditRepo.insert(conn, admin.getBranchId(), admin.getUserId(), admin.getUsername(),
                            AuditAction.DOCTOR_REGISTERED.name(), "DOCTOR",
                            String.valueOf(doctor.getDoctorId()), AuditOutcome.SUCCESS,
                            "userId=" + userId);
                }

                conn.commit();
                return doctor;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to register doctor atomically.", e);
        }
    }

    public boolean updateProfile(
            Doctor doctor, OffsetDateTime expectedUpdatedAt, User admin, AuditRepository auditRepo) {
        String sql = """
                UPDATE doctors
                SET full_name = ?,
                    specialization = ?,
                    qualification = ?,
                    room_no = ?,
                    department_id = ?,
                    registration_no = ?,
                    registration_council = ?,
                    experience_years = ?,
                    contact_phone = ?,
                    email = ?,
                    employment_type = ?,
                    available_for_appointments = ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE branch_id = ?
                  AND doctor_id = ?
                  AND (?::timestamptz IS NULL OR DATE_TRUNC('milliseconds', updated_at) = DATE_TRUNC('milliseconds', ?::timestamptz))
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int updated;
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, doctor.getFullName());
                    ps.setString(2, doctor.getSpecialization());
                    setNullableString(ps, 3, doctor.getQualification());
                    setNullableString(ps, 4, doctor.getRoomNo());
                    setNullableInt(ps, 5, doctor.getDepartmentId());
                    setNullableString(ps, 6, doctor.getRegistrationNo());
                    setNullableString(ps, 7, doctor.getRegistrationCouncil());
                    ps.setInt(8, doctor.getExperienceYears());
                    setNullableString(ps, 9, doctor.getContactPhone());
                    setNullableString(ps, 10, doctor.getEmail());
                    ps.setString(11, doctor.getEmploymentType());
                    ps.setBoolean(12, doctor.isAvailableForAppointments());
                    ps.setInt(13, doctor.getBranchId());
                    ps.setInt(14, doctor.getDoctorId());
                    if (expectedUpdatedAt == null) {
                        ps.setNull(15, Types.TIMESTAMP_WITH_TIMEZONE);
                        ps.setNull(16, Types.TIMESTAMP_WITH_TIMEZONE);
                    } else {
                        ps.setObject(15, expectedUpdatedAt);
                        ps.setObject(16, expectedUpdatedAt);
                    }
                    updated = ps.executeUpdate();
                }

                if (updated == 1 && doctor.getUserId() != null) {
                    try (PreparedStatement userPs = conn.prepareStatement(
                            "UPDATE users SET full_name = ?, updated_at = CURRENT_TIMESTAMP WHERE branch_id = ? AND user_id = ?")) {
                        userPs.setString(1, doctor.getFullName());
                        userPs.setInt(2, doctor.getBranchId());
                        userPs.setInt(3, doctor.getUserId());
                        userPs.executeUpdate();
                    }
                }

                if (updated == 1 && admin != null && auditRepo != null) {
                    auditRepo.insert(conn, admin.getBranchId(), admin.getUserId(), admin.getUsername(),
                            AuditAction.DOCTOR_UPDATED.name(), "DOCTOR",
                            String.valueOf(doctor.getDoctorId()), AuditOutcome.SUCCESS, null);
                }

                conn.commit();
                return updated == 1;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to update doctor profile.", e);
        }
    }

    public boolean updateFees(
            int branchId,
            int doctorId,
            BigDecimal newVisitFee,
            BigDecimal followupFee,
            User admin,
            AuditRepository auditRepo) {
        String sql = """
                UPDATE doctors
                SET new_visit_fee = ?, followup_fee = ?, updated_at = CURRENT_TIMESTAMP
                WHERE branch_id = ? AND doctor_id = ?
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int updated;
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setBigDecimal(1, newVisitFee);
                    ps.setBigDecimal(2, followupFee);
                    ps.setInt(3, branchId);
                    ps.setInt(4, doctorId);
                    updated = ps.executeUpdate();
                }
                if (updated == 1 && admin != null && auditRepo != null) {
                    auditRepo.insert(conn, admin.getBranchId(), admin.getUserId(), admin.getUsername(),
                            AuditAction.DOCTOR_FEE_UPDATED.name(), "DOCTOR",
                            String.valueOf(doctorId), AuditOutcome.SUCCESS,
                            "newFee=" + newVisitFee + ",followupFee=" + followupFee);
                }
                conn.commit();
                return updated == 1;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to update consultation fee.", e);
        }
    }

    public boolean setDoctorActiveStatus(
            int branchId,
            int doctorId,
            boolean active,
            User admin,
            AuditRepository auditRepo) {
        String docSql = """
                UPDATE doctors
                SET is_active = ?, updated_at = CURRENT_TIMESTAMP
                WHERE branch_id = ? AND doctor_id = ?
                RETURNING user_id
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Integer linkedUserId = null;
                boolean found = false;
                try (PreparedStatement ps = conn.prepareStatement(docSql)) {
                    ps.setBoolean(1, active);
                    ps.setInt(2, branchId);
                    ps.setInt(3, doctorId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            found = true;
                            linkedUserId = rs.getObject("user_id", Integer.class);
                        }
                    }
                }
                if (!found) {
                    conn.rollback();
                    return false;
                }
                if (linkedUserId != null) {
                    try (PreparedStatement userPs = conn.prepareStatement(
                            "UPDATE users SET is_active = ?, session_version = session_version + 1, updated_at = CURRENT_TIMESTAMP WHERE branch_id = ? AND user_id = ?")) {
                        userPs.setBoolean(1, active);
                        userPs.setInt(2, branchId);
                        userPs.setInt(3, linkedUserId);
                        userPs.executeUpdate();
                    }
                }
                if (admin != null && auditRepo != null) {
                    auditRepo.insert(conn, admin.getBranchId(), admin.getUserId(), admin.getUsername(),
                            active ? AuditAction.DOCTOR_ACTIVATED.name() : AuditAction.DOCTOR_DEACTIVATED.name(),
                            "DOCTOR", String.valueOf(doctorId), AuditOutcome.SUCCESS, null);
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
            throw new DatabaseException("Failed to update doctor active status.", e);
        }
    }

    private void setNullableString(PreparedStatement ps, int index, String val) throws SQLException {
        if (val == null || val.isBlank()) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, val.trim());
        }
    }

    private void setNullableInt(PreparedStatement ps, int index, Integer val) throws SQLException {
        if (val == null) {
            ps.setNull(index, Types.INTEGER);
        } else {
            ps.setInt(index, val);
        }
    }

    private Doctor mapRow(ResultSet rs) throws SQLException {
        Doctor d = new Doctor();
        d.setDoctorId(rs.getInt("doctor_id"));
        d.setBranchId(rs.getInt("branch_id"));
        d.setUserId(rs.getObject("user_id", Integer.class));
        d.setFullName(rs.getString("full_name"));
        d.setSpecialization(rs.getString("specialization"));
        d.setQualification(rs.getString("qualification"));
        d.setNewVisitFee(rs.getBigDecimal("new_visit_fee"));
        d.setFollowupFee(rs.getBigDecimal("followup_fee"));
        d.setRoomNo(rs.getString("room_no"));
        d.setActive(rs.getBoolean("is_active"));
        d.setDepartmentId(rs.getObject("department_id", Integer.class));
        d.setDepartmentName(rs.getString("department_name"));
        d.setRegistrationNo(rs.getString("registration_no"));
        d.setRegistrationCouncil(rs.getString("registration_council"));
        d.setExperienceYears(rs.getInt("experience_years"));
        d.setContactPhone(rs.getString("contact_phone"));
        d.setEmail(rs.getString("email"));
        d.setEmploymentType(rs.getString("employment_type"));
        d.setAvailableForAppointments(rs.getBoolean("available_for_appointments"));
        d.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return d;
    }
}
