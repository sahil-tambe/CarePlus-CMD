package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.model.*;

import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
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

    public List<Patient> findPotentialDuplicates(
            String phone, String fullName, LocalDate dob, String abhaId) {
        String sql = """
                SELECT * FROM patients
                WHERE branch_id = 1
                  AND (
                        (? IS NOT NULL AND abha_id = ?)
                     OR (? IS NOT NULL AND phone = ?)
                     OR (LOWER(full_name) = LOWER(?) AND (? IS NULL OR date_of_birth = ?))
                  )
                ORDER BY patient_id DESC
                LIMIT 20
                """;
        List<Patient> matches = new ArrayList<>();
        String cleanAbha = blankToNull(abhaId);
        String cleanPhone = blankToNull(phone);
        String cleanName = fullName == null ? "" : fullName.trim();

        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            setNullableString(ps, 1, cleanAbha);
            setNullableString(ps, 2, cleanAbha);
            setNullableString(ps, 3, cleanPhone);
            setNullableString(ps, 4, cleanPhone);
            ps.setString(5, cleanName);
            if (dob == null) {
                ps.setNull(6, Types.DATE);
                ps.setNull(7, Types.DATE);
            } else {
                ps.setDate(6, Date.valueOf(dob));
                ps.setDate(7, Date.valueOf(dob));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    matches.add(mapRow(rs));
                }
            }
            return matches;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to check potential duplicate patients.", e);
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
                    (uhid, abha_id, full_name, phone, alt_phone, email, date_of_birth,
                     age, gender, blood_group, allergies, referral_source, address,
                     city, state, pin_code, emergency_contact_name, emergency_contact_phone,
                     emergency_contact_relation, registered_by, is_active, updated_at, updated_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, ?)
                RETURNING patient_id, created_at, updated_at
                """;

        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (patient.getUhid() == null || patient.getUhid().isBlank()) {
                    patient.setUhid(generateNextUhid(conn));
                }

                try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                    ps.setString(1, patient.getUhid());
                    setNullableString(ps, 2, patient.getAbhaId());
                    ps.setString(3, patient.getFullName().trim());
                    ps.setString(4, patient.getPhone().trim());
                    setNullableString(ps, 5, patient.getAltPhone());
                    setNullableString(ps, 6, patient.getEmail());
                    if (patient.getDateOfBirth() == null) {
                        ps.setNull(7, Types.DATE);
                    } else {
                        ps.setDate(7, Date.valueOf(patient.getDateOfBirth()));
                    }
                    ps.setInt(8, patient.getAge());
                    ps.setString(9, patient.getGender().name());
                    setNullableString(ps, 10, patient.getBloodGroup());
                    setNullableString(ps, 11, patient.getAllergies());
                    ps.setString(12, patient.getReferralSource() == null || patient.getReferralSource().isBlank()
                            ? "Walk-in"
                            : patient.getReferralSource().trim());
                    setNullableString(ps, 13, patient.getAddress());
                    setNullableString(ps, 14, patient.getCity());
                    setNullableString(ps, 15, patient.getState());
                    setNullableString(ps, 16, patient.getPinCode());
                    setNullableString(ps, 17, patient.getEmergencyContactName());
                    setNullableString(ps, 18, patient.getEmergencyContactPhone());
                    setNullableString(ps, 19, patient.getEmergencyContactRelation());
                    setNullableInt(ps, 20, patient.getRegisteredBy());
                    ps.setBoolean(21, patient.isActive());
                    setNullableInt(ps, 22, patient.getRegisteredBy());

                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            patient.setPatientId(rs.getInt("patient_id"));
                            Timestamp createdTs = rs.getTimestamp("created_at");
                            if (createdTs != null) {
                                patient.setCreatedAt(createdTs.toLocalDateTime());
                            }
                            Timestamp updatedTs = rs.getTimestamp("updated_at");
                            if (updatedTs != null) {
                                patient.setUpdatedAt(updatedTs.toLocalDateTime());
                            }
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

    public boolean updatePatient(Patient patient, LocalDateTime expectedUpdatedAt) {
        String sql = """
                UPDATE patients
                SET full_name = ?,
                    phone = ?,
                    alt_phone = ?,
                    email = ?,
                    date_of_birth = ?,
                    age = ?,
                    gender = ?,
                    blood_group = ?,
                    allergies = ?,
                    referral_source = ?,
                    address = ?,
                    city = ?,
                    state = ?,
                    pin_code = ?,
                    emergency_contact_name = ?,
                    emergency_contact_phone = ?,
                    emergency_contact_relation = ?,
                    abha_id = ?,
                    updated_at = CURRENT_TIMESTAMP,
                    updated_by = ?
                WHERE patient_id = ?
                  AND branch_id = 1
                  AND (?::timestamp IS NULL OR DATE_TRUNC('milliseconds', updated_at) = DATE_TRUNC('milliseconds', ?::timestamp))
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, patient.getFullName().trim());
            ps.setString(2, patient.getPhone().trim());
            setNullableString(ps, 3, patient.getAltPhone());
            setNullableString(ps, 4, patient.getEmail());
            if (patient.getDateOfBirth() == null) {
                ps.setNull(5, Types.DATE);
            } else {
                ps.setDate(5, Date.valueOf(patient.getDateOfBirth()));
            }
            ps.setInt(6, patient.getAge());
            ps.setString(7, patient.getGender().name());
            setNullableString(ps, 8, patient.getBloodGroup());
            setNullableString(ps, 9, patient.getAllergies());
            ps.setString(10, patient.getReferralSource() == null || patient.getReferralSource().isBlank()
                    ? "Walk-in" : patient.getReferralSource().trim());
            setNullableString(ps, 11, patient.getAddress());
            setNullableString(ps, 12, patient.getCity());
            setNullableString(ps, 13, patient.getState());
            setNullableString(ps, 14, patient.getPinCode());
            setNullableString(ps, 15, patient.getEmergencyContactName());
            setNullableString(ps, 16, patient.getEmergencyContactPhone());
            setNullableString(ps, 17, patient.getEmergencyContactRelation());
            setNullableString(ps, 18, patient.getAbhaId());
            setNullableInt(ps, 19, patient.getUpdatedBy());
            ps.setInt(20, patient.getPatientId());
            if (expectedUpdatedAt == null) {
                ps.setNull(21, Types.TIMESTAMP);
                ps.setNull(22, Types.TIMESTAMP);
            } else {
                Timestamp expectedTs = Timestamp.valueOf(expectedUpdatedAt);
                ps.setTimestamp(21, expectedTs);
                ps.setTimestamp(22, expectedTs);
            }
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to update patient ID: " + patient.getPatientId(), e);
        }
    }

    public boolean hasActiveAdmissions(int patientId) {
        String sql = "SELECT 1 FROM ipd_admissions WHERE branch_id = 1 AND patient_id = ? AND status = 'ADMITTED' LIMIT 1";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, patientId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to check active admissions for patient.", e);
        }
    }

    public boolean hasUnpaidInvoices(int patientId) {
        String sql = "SELECT 1 FROM invoices WHERE branch_id = 1 AND patient_id = ? AND status IN ('UNPAID', 'PARTIAL') LIMIT 1";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, patientId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to check unpaid invoices for patient.", e);
        }
    }

    public boolean updateActiveStatus(int patientId, boolean active, Integer updatedBy) {
        String sql = """
                UPDATE patients
                SET is_active = ?,
                    updated_at = CURRENT_TIMESTAMP,
                    updated_by = ?
                WHERE patient_id = ? AND branch_id = 1
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBoolean(1, active);
            setNullableInt(ps, 2, updatedBy);
            ps.setInt(3, patientId);
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to update patient active status.", e);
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
        return searchPaged(keyword, true, 50, 0);
    }

    public List<Patient> searchPaged(String keyword, boolean includeInactive, int limit, int offset) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        int safeOffset = Math.max(0, offset);
        String trimmed = keyword.trim();
        String pattern = "%" + trimmed + "%";
        Integer exactId = trimmed.matches("^\\d+$") ? safeParseInt(trimmed) : null;

        String sql = """
                SELECT * FROM patients
                WHERE branch_id = 1
                  AND (? OR is_active = TRUE)
                  AND (
                        (? IS NOT NULL AND patient_id = ?)
                     OR LOWER(full_name) LIKE LOWER(?)
                     OR phone LIKE ?
                     OR COALESCE(alt_phone, '') LIKE ?
                     OR UPPER(uhid) LIKE UPPER(?)
                     OR COALESCE(abha_id, '') LIKE ?
                  )
                ORDER BY patient_id DESC
                LIMIT ? OFFSET ?
                """;
        List<Patient> results = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBoolean(1, includeInactive);
            setNullableInt(ps, 2, exactId);
            setNullableInt(ps, 3, exactId);
            ps.setString(4, pattern);
            ps.setString(5, pattern);
            ps.setString(6, pattern);
            ps.setString(7, pattern);
            ps.setString(8, pattern);
            ps.setInt(9, safeLimit);
            ps.setInt(10, safeOffset);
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

    public List<Appointment> findAppointmentsByPatient(int patientId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        String sql = """
                SELECT appointment_id, branch_id, patient_id, doctor_id, appointment_date, slot_time,
                       token_no, visit_type, chief_complaint, status
                FROM appointments
                WHERE branch_id = 1 AND patient_id = ?
                ORDER BY appointment_date DESC, token_no DESC
                LIMIT ?
                """;
        List<Appointment> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, patientId);
            ps.setInt(2, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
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
                    list.add(a);
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load patient appointments.", e);
        }
    }

    public List<Invoice> findInvoicesByPatient(int patientId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        String sql = """
                SELECT invoice_id, invoice_no, patient_id, total_amount, paid_amount, status, created_at
                FROM invoices
                WHERE branch_id = 1 AND patient_id = ?
                ORDER BY created_at DESC, invoice_id DESC
                LIMIT ?
                """;
        List<Invoice> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, patientId);
            ps.setInt(2, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Invoice inv = new Invoice();
                    inv.setInvoiceId(rs.getInt("invoice_id"));
                    inv.setInvoiceNo(rs.getString("invoice_no"));
                    inv.setPatientId(rs.getInt("patient_id"));
                    inv.setTotalAmount(rs.getBigDecimal("total_amount"));
                    inv.setPaidAmount(rs.getBigDecimal("paid_amount"));
                    inv.setStatus(InvoiceStatus.valueOf(rs.getString("status")));
                    Timestamp ts = rs.getTimestamp("created_at");
                    if (ts != null) {
                        inv.setCreatedAt(ts.toLocalDateTime());
                    }
                    list.add(inv);
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load patient invoices.", e);
        }
    }

    public List<IpdAdmission> findIpdAdmissionsByPatient(int patientId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        String sql = """
                SELECT admission_id, patient_id, bed_id, doctor_id, admission_notes,
                       admitted_at, discharged_at, status
                FROM ipd_admissions
                WHERE branch_id = 1 AND patient_id = ?
                ORDER BY admitted_at DESC
                LIMIT ?
                """;
        List<IpdAdmission> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, patientId);
            ps.setInt(2, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    IpdAdmission ipd = new IpdAdmission();
                    ipd.setAdmissionId(rs.getInt("admission_id"));
                    ipd.setPatientId(rs.getInt("patient_id"));
                    ipd.setBedId(rs.getInt("bed_id"));
                    ipd.setDoctorId(rs.getInt("doctor_id"));
                    ipd.setAdmissionNotes(rs.getString("admission_notes"));
                    Timestamp admTs = rs.getTimestamp("admitted_at");
                    if (admTs != null) {
                        ipd.setAdmittedAt(admTs.toLocalDateTime());
                    }
                    Timestamp disTs = rs.getTimestamp("discharged_at");
                    if (disTs != null) {
                        ipd.setDischargedAt(disTs.toLocalDateTime());
                    }
                    ipd.setStatus(rs.getString("status"));
                    list.add(ipd);
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load patient IPD admissions.", e);
        }
    }

    public List<Patient> findAllForExport() {
        List<Patient> patients = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement("SELECT * FROM patients WHERE branch_id = 1 ORDER BY patient_id");
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                patients.add(mapRow(rs));
            }
            return patients;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to export patients.", e);
        }
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    private void setNullableString(PreparedStatement ps, int index, String val) throws SQLException {
        String clean = blankToNull(val);
        if (clean == null) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, clean);
        }
    }

    private void setNullableInt(PreparedStatement ps, int index, Integer val) throws SQLException {
        if (val == null) {
            ps.setNull(index, Types.INTEGER);
        } else {
            ps.setInt(index, val);
        }
    }

    private Integer safeParseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Patient mapRow(ResultSet rs) throws SQLException {
        Patient p = new Patient();
        p.setPatientId(rs.getInt("patient_id"));
        p.setUhid(rs.getString("uhid"));
        p.setAbhaId(rs.getString("abha_id"));
        p.setFullName(rs.getString("full_name"));
        p.setPhone(rs.getString("phone"));
        p.setAltPhone(rs.getString("alt_phone"));
        p.setEmail(rs.getString("email"));
        Date dob = rs.getDate("date_of_birth");
        if (dob != null) {
            p.setDateOfBirth(dob.toLocalDate());
        }
        p.setAge(rs.getInt("age"));
        p.setGender(Gender.valueOf(rs.getString("gender")));
        p.setBloodGroup(rs.getString("blood_group"));
        p.setAllergies(rs.getString("allergies"));
        p.setReferralSource(rs.getString("referral_source"));
        p.setAddress(rs.getString("address"));
        p.setCity(rs.getString("city"));
        p.setState(rs.getString("state"));
        p.setPinCode(rs.getString("pin_code"));
        p.setEmergencyContactName(rs.getString("emergency_contact_name"));
        p.setEmergencyContactPhone(rs.getString("emergency_contact_phone"));
        p.setEmergencyContactRelation(rs.getString("emergency_contact_relation"));
        p.setRegisteredBy(rs.getObject("registered_by", Integer.class));
        p.setActive(rs.getBoolean("is_active"));
        Timestamp ts = rs.getTimestamp("created_at");
        if (ts != null) {
            p.setCreatedAt(ts.toLocalDateTime());
        }
        Timestamp updTs = rs.getTimestamp("updated_at");
        if (updTs != null) {
            p.setUpdatedAt(updTs.toLocalDateTime());
        }
        p.setUpdatedBy(rs.getObject("updated_by", Integer.class));
        return p;
    }
}
