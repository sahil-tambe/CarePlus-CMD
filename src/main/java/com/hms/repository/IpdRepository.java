package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.Bed;
import com.hms.model.IpdAdmission;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class IpdRepository {

    public List<Bed> findAvailableBeds(int branchId) {
        String sql = """
                SELECT bed_id, branch_id, ward_name, bed_number, daily_rate, status
                FROM beds
                WHERE branch_id = ? AND status = 'AVAILABLE'
                ORDER BY ward_name, bed_number
                """;
        List<Bed> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Bed b = new Bed();
                    b.setBedId(rs.getInt("bed_id"));
                    b.setBranchId(rs.getInt("branch_id"));
                    b.setWardName(rs.getString("ward_name"));
                    b.setBedNumber(rs.getString("bed_number"));
                    b.setDailyRate(rs.getBigDecimal("daily_rate"));
                    b.setStatus(rs.getString("status"));
                    list.add(b);
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to fetch available beds.", e);
        }
    }

    public Bed findBedById(int bedId) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            return findBedById(conn, bedId);
        } catch (SQLException e) {
            throw new DatabaseException("Failed to fetch bed ID " + bedId, e);
        }
    }

    public Bed findBedById(Connection conn, int bedId) throws SQLException {
        String sql = "SELECT bed_id, branch_id, ward_name, bed_number, daily_rate, status FROM beds WHERE bed_id = ? AND branch_id = 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, bedId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new ResourceNotFoundException("Bed not found with ID: " + bedId);
                }
                Bed b = new Bed();
                b.setBedId(rs.getInt("bed_id"));
                b.setBranchId(rs.getInt("branch_id"));
                b.setWardName(rs.getString("ward_name"));
                b.setBedNumber(rs.getString("bed_number"));
                b.setDailyRate(rs.getBigDecimal("daily_rate"));
                b.setStatus(rs.getString("status"));
                return b;
            }
        }
    }

    public Optional<IpdAdmission> findActiveAdmissionByPatient(int patientId) {
        String sql = "SELECT * FROM ipd_admissions WHERE patient_id = ? AND branch_id = 1 AND status = 'ADMITTED'";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, patientId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(mapAdmission(rs));
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to check active admission for patient " + patientId, e);
        }
    }

    public Optional<IpdAdmission> findActiveAdmissionById(int admissionId) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            return findActiveAdmissionById(conn, admissionId);
        } catch (SQLException e) {
            throw new DatabaseException("Failed to find active admission " + admissionId, e);
        }
    }

    public Optional<IpdAdmission> findActiveAdmissionById(Connection conn, int admissionId) throws SQLException {
        String sql = "SELECT * FROM ipd_admissions WHERE admission_id = ? AND branch_id = 1 AND status = 'ADMITTED'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, admissionId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(mapAdmission(rs));
            }
        }
    }

    public List<IpdAdmission> findActiveAdmissions() {
        String sql = "SELECT * FROM ipd_admissions WHERE branch_id = 1 AND status = 'ADMITTED' ORDER BY admitted_at DESC";
        List<IpdAdmission> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql);
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapAdmission(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to list active IPD admissions.", e);
        }
    }

    public IpdAdmission admitPatient(int patientId, int doctorId, int bedId, String notes) {
        String checkPatientSql = "SELECT 1 FROM patients WHERE patient_id = ? AND branch_id = 1";
        String checkDoctorSql = "SELECT is_active FROM doctors WHERE doctor_id = ? AND branch_id = 1";
        String checkPatientActiveSql = "SELECT admission_id FROM ipd_admissions WHERE patient_id = ? AND branch_id = 1 AND status = 'ADMITTED'";
        String occupyBedSql = "UPDATE beds SET status = 'OCCUPIED' WHERE bed_id = ? AND branch_id = 1 AND status = 'AVAILABLE'";
        String insertAdmSql = """
                INSERT INTO ipd_admissions (patient_id, doctor_id, bed_id, admission_notes, status)
                VALUES (?, ?, ?, ?, 'ADMITTED')
                RETURNING admission_id, admitted_at
                """;

        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // 1. Validate patient exists
                try (PreparedStatement checkPatient = conn.prepareStatement(checkPatientSql)) {
                    checkPatient.setInt(1, patientId);
                    try (ResultSet rs = checkPatient.executeQuery()) {
                        if (!rs.next()) {
                            throw new ResourceNotFoundException("Patient not found with ID: " + patientId);
                        }
                    }
                }

                // 2. Validate doctor exists and is active
                try (PreparedStatement checkDoc = conn.prepareStatement(checkDoctorSql)) {
                    checkDoc.setInt(1, doctorId);
                    try (ResultSet rs = checkDoc.executeQuery()) {
                        if (!rs.next()) {
                            throw new ResourceNotFoundException("Doctor not found with ID: " + doctorId);
                        }
                        if (!rs.getBoolean("is_active")) {
                            throw new ValidationException("Cannot admit patient: Doctor is currently inactive.");
                        }
                    }
                }

                // 3. Prevent duplicate active admission for same patient
                try (PreparedStatement checkPs = conn.prepareStatement(checkPatientActiveSql)) {
                    checkPs.setInt(1, patientId);
                    try (ResultSet rs = checkPs.executeQuery()) {
                        if (rs.next()) {
                            throw new ValidationException("Patient is already actively admitted under Admission #"
                                    + rs.getInt("admission_id") + ". Discharge the patient before re-admitting.");
                        }
                    }
                }

                // 4. Atomically update bed status to OCCUPIED
                int rows;
                try (PreparedStatement ps = conn.prepareStatement(occupyBedSql)) {
                    ps.setInt(1, bedId);
                    rows = ps.executeUpdate();
                }
                if (rows == 0) {
                    throw new ValidationException("Bed ID " + bedId + " is not available for admission (already occupied, under maintenance, or does not exist).");
                }

                IpdAdmission adm = new IpdAdmission();
                adm.setPatientId(patientId);
                adm.setDoctorId(doctorId);
                adm.setBedId(bedId);
                adm.setAdmissionNotes(notes);
                adm.setStatus("ADMITTED");

                try (PreparedStatement ps = conn.prepareStatement(insertAdmSql)) {
                    ps.setInt(1, patientId);
                    ps.setInt(2, doctorId);
                    ps.setInt(3, bedId);
                    ps.setString(4, notes);

                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        adm.setAdmissionId(rs.getInt("admission_id"));
                        adm.setAdmittedAt(rs.getTimestamp("admitted_at").toLocalDateTime());
                    }
                }
                conn.commit();
                return adm;
            } catch (SQLException e) {
                conn.rollback();
                if (e.getSQLState() != null && e.getSQLState().equals("23505")) {
                    throw new ValidationException("Admission conflict: Bed or patient already has an active admission.");
                }
                throw new DatabaseException("Failed to admit patient to bed " + bedId, e);
            } catch (ValidationException | ResourceNotFoundException ve) {
                conn.rollback();
                throw ve;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Database error during IPD admission.", e);
        }
    }

    public void markDischargedAndReleaseBed(Connection conn, int admissionId, int bedId, LocalDateTime dischargeTime) throws SQLException {
        String updateAdmSql = """
                UPDATE ipd_admissions
                SET discharged_at = ?, status = 'DISCHARGED'
                WHERE admission_id = ? AND branch_id = 1 AND status = 'ADMITTED'
                """;
        String releaseBedSql = "UPDATE beds SET status = 'AVAILABLE' WHERE bed_id = ? AND branch_id = 1";

        int updated;
        try (PreparedStatement ps = conn.prepareStatement(updateAdmSql)) {
            ps.setTimestamp(1, Timestamp.valueOf(dischargeTime));
            ps.setInt(2, admissionId);
            updated = ps.executeUpdate();
        }
        if (updated == 0) {
            throw new ValidationException(
                    "Admission ID " + admissionId + " is already discharged or does not exist.");
        }
        try (PreparedStatement ps = conn.prepareStatement(releaseBedSql)) {
            ps.setInt(1, bedId);
            ps.executeUpdate();
        }
    }

    public IpdAdmission markDischargedAndReleaseBed(int admissionId, int bedId, LocalDateTime dischargeTime) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                markDischargedAndReleaseBed(conn, admissionId, bedId, dischargeTime);
                conn.commit();

                IpdAdmission adm = new IpdAdmission();
                adm.setAdmissionId(admissionId);
                adm.setBedId(bedId);
                adm.setDischargedAt(dischargeTime);
                adm.setStatus("DISCHARGED");
                return adm;
            } catch (SQLException e) {
                conn.rollback();
                throw new DatabaseException("Failed to discharge admission " + admissionId, e);
            } catch (ValidationException ve) {
                conn.rollback();
                throw ve;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Database error during IPD discharge.", e);
        }
    }

    private IpdAdmission mapAdmission(ResultSet rs) throws SQLException {
        IpdAdmission adm = new IpdAdmission();
        adm.setAdmissionId(rs.getInt("admission_id"));
        adm.setPatientId(rs.getInt("patient_id"));
        adm.setDoctorId(rs.getInt("doctor_id"));
        adm.setBedId(rs.getInt("bed_id"));
        adm.setAdmittedAt(rs.getTimestamp("admitted_at").toLocalDateTime());
        Timestamp dis = rs.getTimestamp("discharged_at");
        if (dis != null) {
            adm.setDischargedAt(dis.toLocalDateTime());
        }
        adm.setAdmissionNotes(rs.getString("admission_notes"));
        adm.setStatus(rs.getString("status"));
        return adm;
    }
}
