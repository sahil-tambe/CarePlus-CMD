package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.model.Gender;
import com.hms.model.Patient;

import java.sql.*;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class PatientRepository {

    public boolean existsDuplicate(String phone, String fullName) {
        String sql = """
                SELECT 1 FROM patients
                WHERE branch_id = 1 AND phone = ? AND LOWER(full_name) = LOWER(?)
                LIMIT 1
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, phone);
            ps.setString(2, fullName.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to check duplicate patient.", e);
        }
    }

    public int countTotalPatients() {
        String sql = "SELECT COUNT(*) FROM patients WHERE branch_id = 1";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql);
                ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to count patients.", e);
        }
    }

    public String generateNextUhid(Connection conn) throws SQLException {
        int currentYear = Year.now().getValue();
        String yearPrefix = "HMS-" + currentYear + "-";

        // Acquire transaction-level advisory lock on the year key.
        // This serializes UHID generation for the year across all concurrent transactions,
        // including when 0 rows exist yet (such as the first patient of a new year).
        String lockSql = "SELECT pg_advisory_xact_lock(hashtext(?))";
        try (PreparedStatement lockPs = conn.prepareStatement(lockSql)) {
            lockPs.setString(1, "uhid_seq_" + currentYear);
            lockPs.execute();
        }

        String sql = """
                SELECT COALESCE(MAX(CAST(SUBSTRING(uhid FROM 'HMS-[0-9]{4}-([0-9]+)') AS INTEGER)), 0) + 1 AS next_seq
                FROM patients
                WHERE uhid LIKE ?
                """;
        int nextSeq = 1;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, yearPrefix + "%");
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    nextSeq = rs.getInt("next_seq");
                }
            }
        }
        return String.format("%s%04d", yearPrefix, nextSeq);
    }

    public Patient save(Patient patient) {
        String insertSql = """
                INSERT INTO patients
                    (uhid, abha_id, full_name, phone, age, gender, blood_group, allergies, referral_source, address)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING patient_id, created_at
                """;

        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (patient.getUhid() == null || patient.getUhid().isBlank()) {
                    patient.setUhid(generateNextUhid(conn));
                }

                try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                    ps.setString(1, patient.getUhid());
                    ps.setString(2, blankToNull(patient.getAbhaId()));
                    ps.setString(3, patient.getFullName().trim());
                    ps.setString(4, patient.getPhone().trim());
                    ps.setInt(5, patient.getAge());
                    ps.setString(6, patient.getGender().name());
                    ps.setString(7, blankToNull(patient.getBloodGroup()));
                    ps.setString(8, blankToNull(patient.getAllergies()));
                    ps.setString(9, patient.getReferralSource() == null || patient.getReferralSource().isBlank()
                            ? "Walk-in"
                            : patient.getReferralSource().trim());
                    ps.setString(10, blankToNull(patient.getAddress()));

                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            patient.setPatientId(rs.getInt("patient_id"));
                            patient.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
                        }
                    }
                }
                conn.commit();
                return patient;
            } catch (SQLException e) {
                conn.rollback();
                throw new DatabaseException("Failed to save patient: " + patient.getFullName(), e);
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Database connection error during patient registration.", e);
        }
    }

    public Optional<Patient> findById(int patientId) {
        String sql = "SELECT * FROM patients WHERE patient_id = ? AND branch_id = 1";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, patientId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to find patient by ID: " + patientId, e);
        }
    }

    public Optional<Patient> findByUhid(String uhid) {
        String sql = "SELECT * FROM patients WHERE branch_id = 1 AND UPPER(uhid) = UPPER(?)";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uhid.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to find patient by UHID: " + uhid, e);
        }
    }

    public List<Patient> search(String keyword) {
        String pattern = "%" + keyword.trim() + "%";
        String sql = """
                SELECT * FROM patients
                WHERE branch_id = 1 AND (LOWER(full_name) LIKE LOWER(?)
                   OR phone LIKE ?
                   OR UPPER(uhid) LIKE UPPER(?)
                   OR COALESCE(abha_id, '') LIKE ?)
                ORDER BY patient_id DESC
                LIMIT 50
                """;
        List<Patient> results = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, pattern);
            ps.setString(2, pattern);
            ps.setString(3, pattern);
            ps.setString(4, pattern);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapRow(rs));
                }
            }
            return results;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to search patients.", e);
        }
    }

    public List<Patient> findAllForExport() {
        List<Patient> patients = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection(); PreparedStatement ps = conn.prepareStatement("SELECT * FROM patients WHERE branch_id = 1 ORDER BY patient_id"); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) patients.add(mapRow(rs));
            return patients;
        } catch (SQLException e) { throw new DatabaseException("Failed to export patients.", e); }
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    private Patient mapRow(ResultSet rs) throws SQLException {
        Patient p = new Patient();
        p.setPatientId(rs.getInt("patient_id"));
        p.setUhid(rs.getString("uhid"));
        p.setAbhaId(rs.getString("abha_id"));
        p.setFullName(rs.getString("full_name"));
        p.setPhone(rs.getString("phone"));
        p.setAge(rs.getInt("age"));
        p.setGender(Gender.valueOf(rs.getString("gender")));
        p.setBloodGroup(rs.getString("blood_group"));
        p.setAllergies(rs.getString("allergies"));
        p.setReferralSource(rs.getString("referral_source"));
        p.setAddress(rs.getString("address"));
        Timestamp ts = rs.getTimestamp("created_at");
        if (ts != null) {
            p.setCreatedAt(ts.toLocalDateTime());
        }
        return p;
    }
}
