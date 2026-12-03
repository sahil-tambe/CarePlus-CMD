package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.model.Doctor;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class DoctorRepository {

    public List<Doctor> findAllActive(int branchId) {
        String sql = """
                SELECT * FROM doctors
                WHERE branch_id = ? AND is_active = TRUE
                ORDER BY doctor_id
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

    public Optional<Doctor> findById(int doctorId) {
        String sql = "SELECT * FROM doctors WHERE doctor_id = ? AND branch_id = 1";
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

    private Doctor mapRow(ResultSet rs) throws SQLException {
        Doctor d = new Doctor();
        d.setDoctorId(rs.getInt("doctor_id"));
        d.setBranchId(rs.getInt("branch_id"));
        int uid = rs.getInt("user_id");
        d.setUserId(rs.wasNull() ? null : uid);
        d.setFullName(rs.getString("full_name"));
        d.setSpecialization(rs.getString("specialization"));
        d.setQualification(rs.getString("qualification"));
        d.setNewVisitFee(rs.getBigDecimal("new_visit_fee"));
        d.setFollowupFee(rs.getBigDecimal("followup_fee"));
        d.setRoomNo(rs.getString("room_no"));
        d.setActive(rs.getBoolean("is_active"));
        return d;
    }
}