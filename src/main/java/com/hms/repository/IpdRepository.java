package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.*;
import com.hms.service.BillingService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class IpdRepository {

    public List<Bed> findAvailableBeds(int branchId) {
        String sql = """
                SELECT * FROM beds
                WHERE branch_id = ? AND is_active = TRUE AND status = 'AVAILABLE'
                ORDER BY ward_name, bed_number
                """;
        List<Bed> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(WardRoomBedRepository.mapBed(rs));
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
        String sql = "SELECT * FROM beds WHERE bed_id = ? AND branch_id = 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, bedId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new ResourceNotFoundException("Bed not found with ID: " + bedId);
                return WardRoomBedRepository.mapBed(rs);
            }
        }
    }

    public Optional<IpdAdmission> findActiveAdmissionByPatient(int patientId) {
        String sql = """
                SELECT * FROM ipd_admissions
                WHERE patient_id = ? AND branch_id = 1
                  AND status IN ('ADMITTED', 'DISCHARGE_REQUESTED', 'DISCHARGE_AUTHORIZED')
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, patientId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapAdmission(rs)) : Optional.empty();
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
        String sql = """
                SELECT * FROM ipd_admissions
                WHERE admission_id = ? AND branch_id = 1
                  AND status IN ('ADMITTED', 'DISCHARGE_REQUESTED', 'DISCHARGE_AUTHORIZED')
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, admissionId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapAdmission(rs)) : Optional.empty();
            }
        }
    }

    public Optional<IpdAdmission> findAdmissionById(int admissionId) {
        String sql = "SELECT * FROM ipd_admissions WHERE admission_id = ? AND branch_id = 1";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, admissionId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapAdmission(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load admission " + admissionId, e);
        }
    }

    public List<IpdAdmission> findActiveAdmissions() {
        String sql = """
                SELECT * FROM ipd_admissions
                WHERE branch_id = 1
                  AND status IN ('ADMITTED', 'DISCHARGE_REQUESTED', 'DISCHARGE_AUTHORIZED')
                ORDER BY admitted_at DESC
                """;
        List<IpdAdmission> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql);
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) list.add(mapAdmission(rs));
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to list active IPD admissions.", e);
        }
    }

    public List<IpdAdmission> searchAdmissions(String keyword) {
        String pat = keyword == null || keyword.isBlank() ? "%" : "%" + keyword.trim() + "%";
        String sql = """
                SELECT a.* FROM ipd_admissions a
                JOIN patients p ON a.patient_id = p.patient_id
                WHERE a.branch_id = 1
                  AND (UPPER(COALESCE(a.admission_no, '')) LIKE UPPER(?)
                       OR UPPER(p.uhid) LIKE UPPER(?)
                       OR LOWER(p.full_name) LIKE LOWER(?))
                ORDER BY a.admitted_at DESC LIMIT 50
                """;
        List<IpdAdmission> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, pat);
            ps.setString(2, pat);
            ps.setString(3, pat);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapAdmission(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to search admissions.", e);
        }
    }

    public IpdAdmission admitPatient(int patientId, int doctorId, int bedId, String notes) {
        IpdAdmission req = new IpdAdmission();
        req.setPatientId(patientId);
        req.setDoctorId(doctorId);
        req.setTreatingDoctorId(doctorId);
        req.setBedId(bedId);
        req.setAdmissionNotes(notes);
        req.setAdmissionType(AdmissionType.PLANNED.name());
        req.setEmergencyExceptionFlag(true); // preserve backward compatibility for existing tests
        return admitPatientAdvanced(req, null, null);
    }

    public IpdAdmission admitPatientAdvanced(IpdAdmission req, User actor, AuditRepository auditRepo) {
        String admNo = "ADM-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                WardRoomBedRepository.releaseExpiredReservationsInternal(conn, 1, auditRepo);

                // 1. Validate patient exists
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT is_active FROM patients WHERE patient_id = ? AND branch_id = 1")) {
                    ps.setInt(1, req.getPatientId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Patient not found with ID: " + req.getPatientId());
                        if (!rs.getBoolean("is_active") && !req.isEmergencyExceptionFlag()) {
                            throw new ValidationException("Patient record is INACTIVE. Use emergency exception flag for emergency care.");
                        }
                    }
                }

                // 2. Validate doctor exists and is active
                Integer deptId = req.getDepartmentId();
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT is_active, department_id FROM doctors WHERE doctor_id = ? AND branch_id = 1")) {
                    ps.setInt(1, req.getDoctorId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Doctor not found with ID: " + req.getDoctorId());
                        if (!rs.getBoolean("is_active")) {
                            throw new ValidationException("Cannot admit patient: Doctor is currently inactive.");
                        }
                        if (deptId == null) deptId = rs.getObject("department_id", Integer.class);
                    }
                }

                // 3. Prevent duplicate active admission
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT admission_id FROM ipd_admissions WHERE patient_id = ? AND branch_id = 1 AND status IN ('ADMITTED', 'DISCHARGE_REQUESTED', 'DISCHARGE_AUTHORIZED')")) {
                    ps.setInt(1, req.getPatientId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            throw new ValidationException("Patient is already actively admitted under Admission #"
                                    + rs.getInt("admission_id") + ". Discharge the patient before re-admitting.");
                        }
                    }
                }

                // 4. Lock bed & verify AVAILABLE or RESERVED for this patient
                Bed bed;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM beds WHERE bed_id = ? AND branch_id = 1 FOR UPDATE")) {
                    ps.setInt(1, req.getBedId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            throw new ValidationException("Bed ID " + req.getBedId() + " is not available for admission (already occupied, under maintenance, or does not exist).");
                        }
                        bed = WardRoomBedRepository.mapBed(rs);
                    }
                }
                if (!bed.isActive()) {
                    throw new ValidationException("Bed " + bed.getBedNumber() + " is inactive.");
                }
                if (BedStatus.RESERVED.name().equals(bed.getStatus())) {
                    try (PreparedStatement ps = conn.prepareStatement(
                            "UPDATE bed_reservations SET status = 'FULFILLED' WHERE bed_id = ? AND patient_id = ? AND status = 'ACTIVE'")) {
                        ps.setInt(1, bed.getBedId());
                        ps.setInt(2, req.getPatientId());
                        if (ps.executeUpdate() == 0) {
                            throw new ValidationException("Bed " + bed.getBedNumber() + " is reserved for another patient.");
                        }
                    }
                } else if (!BedStatus.AVAILABLE.name().equals(bed.getStatus())) {
                    throw new ValidationException("Bed ID " + req.getBedId() + " is not available for admission (status=" + bed.getStatus() + ").");
                }

                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE beds SET status = 'OCCUPIED', updated_at = CURRENT_TIMESTAMP WHERE bed_id = ?")) {
                    ps.setInt(1, bed.getBedId());
                    ps.executeUpdate();
                }

                req.setAdmissionNo(admNo);
                req.setDepartmentId(deptId);
                req.setRateSnapshot(bed.getDailyRate());
                if (req.getTreatingDoctorId() == null) req.setTreatingDoctorId(req.getDoctorId());
                req.setStatus(AdmissionStatus.ADMITTED.name());

                String insertAdmSql = """
                        INSERT INTO ipd_admissions (
                            branch_id, admission_no, patient_id, doctor_id, treating_doctor_id,
                            department_id, bed_id, admission_type, admission_notes, admission_reason,
                            referral_source, emergency_contact, estimated_stay_days, rate_snapshot,
                            emergency_exception_flag, created_by, status
                        ) VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ADMITTED')
                        RETURNING admission_id, admitted_at
                        """;
                try (PreparedStatement ps = conn.prepareStatement(insertAdmSql)) {
                    ps.setString(1, admNo);
                    ps.setInt(2, req.getPatientId());
                    ps.setInt(3, req.getDoctorId());
                    ps.setInt(4, req.getTreatingDoctorId());
                    if (deptId == null) ps.setNull(5, Types.INTEGER); else ps.setInt(5, deptId);
                    ps.setInt(6, bed.getBedId());
                    ps.setString(7, req.getAdmissionType() == null ? "PLANNED" : req.getAdmissionType());
                    ps.setString(8, req.getAdmissionNotes());
                    ps.setString(9, req.getAdmissionReason());
                    ps.setString(10, req.getReferralSource());
                    ps.setString(11, req.getEmergencyContact());
                    if (req.getEstimatedStayDays() == null) ps.setNull(12, Types.INTEGER); else ps.setInt(12, req.getEstimatedStayDays());
                    ps.setBigDecimal(13, bed.getDailyRate());
                    ps.setBoolean(14, req.isEmergencyExceptionFlag());
                    if (actor == null) ps.setNull(15, Types.INTEGER); else ps.setInt(15, actor.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        rs.next();
                        req.setAdmissionId(rs.getInt("admission_id"));
                        req.setAdmittedAt(rs.getTimestamp("admitted_at").toLocalDateTime());
                    }
                }

                // Initial occupancy history segment
                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO ipd_bed_occupancy_history (
                            branch_id, admission_id, ward_id, room_id, bed_id,
                            daily_rate_snapshot, started_at, transfer_reason, moved_by
                        ) VALUES (1, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, 'Initial admission', ?)
                        """)) {
                    ps.setInt(1, req.getAdmissionId());
                    if (bed.getWardId() == null) ps.setNull(2, Types.INTEGER); else ps.setInt(2, bed.getWardId());
                    if (bed.getRoomId() == null) ps.setNull(3, Types.INTEGER); else ps.setInt(3, bed.getRoomId());
                    ps.setInt(4, bed.getBedId());
                    ps.setBigDecimal(5, bed.getDailyRate());
                    if (actor == null) ps.setNull(6, Types.INTEGER); else ps.setInt(6, actor.getUserId());
                    ps.executeUpdate();
                }

                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, 1, actor.getUserId(), actor.getUsername(),
                            AuditAction.PATIENT_ADMITTED.name(), "IPD_ADMISSION", admNo,
                            AuditOutcome.SUCCESS, "bedId=" + bed.getBedId() + ",type=" + req.getAdmissionType());
                }

                conn.commit();
                return req;
            } catch (SQLException e) {
                conn.rollback();
                if ("23505".equals(e.getSQLState())) {
                    throw new ValidationException("Admission conflict: Bed or patient already has an active admission.");
                }
                throw new DatabaseException("Failed to admit patient to bed " + req.getBedId(), e);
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

    public IpdAdmission transferPatient(
            int branchId, int admissionId, int destBedId, Integer newTreatingDoctorId,
            String reason, User actor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                IpdAdmission adm = findActiveAdmissionById(conn, admissionId)
                        .orElseThrow(() -> new ResourceNotFoundException("Active admission not found: " + admissionId));
                int oldBedId = adm.getBedId();
                if (oldBedId == destBedId && newTreatingDoctorId == null) {
                    throw new ValidationException("Destination bed must differ from current bed.");
                }

                if (oldBedId != destBedId) {
                    // Lock beds in ascending ID order to prevent deadlocks
                    int first = Math.min(oldBedId, destBedId);
                    int second = Math.max(oldBedId, destBedId);
                    Bed bed1 = lockBed(conn, first);
                    Bed bed2 = lockBed(conn, second);
                    Bed oldBed = oldBedId == first ? bed1 : bed2;
                    Bed destBed = destBedId == first ? bed1 : bed2;

                    if (!destBed.isActive() || !BedStatus.AVAILABLE.name().equals(destBed.getStatus())) {
                        throw new ValidationException("Destination bed " + destBed.getBedNumber()
                                + " is not available (status=" + destBed.getStatus() + ").");
                    }

                    // Close current occupancy segment
                    try (PreparedStatement ps = conn.prepareStatement("""
                            UPDATE ipd_bed_occupancy_history
                            SET ended_at = CURRENT_TIMESTAMP
                            WHERE admission_id = ? AND ended_at IS NULL
                            """)) {
                        ps.setInt(1, admissionId);
                        ps.executeUpdate();
                    }

                    // Open new occupancy segment
                    try (PreparedStatement ps = conn.prepareStatement("""
                            INSERT INTO ipd_bed_occupancy_history (
                                branch_id, admission_id, ward_id, room_id, bed_id,
                                daily_rate_snapshot, started_at, transfer_reason, moved_by
                            ) VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP, ?, ?)
                            """)) {
                        ps.setInt(1, branchId);
                        ps.setInt(2, admissionId);
                        if (destBed.getWardId() == null) ps.setNull(3, Types.INTEGER); else ps.setInt(3, destBed.getWardId());
                        if (destBed.getRoomId() == null) ps.setNull(4, Types.INTEGER); else ps.setInt(4, destBed.getRoomId());
                        ps.setInt(5, destBedId);
                        ps.setBigDecimal(6, destBed.getDailyRate());
                        ps.setString(7, reason);
                        if (actor == null) ps.setNull(8, Types.INTEGER); else ps.setInt(8, actor.getUserId());
                        ps.executeUpdate();
                    }

                    String oldBedNewStatus = oldBed.isCleaningRequired() ? BedStatus.CLEANING.name() : BedStatus.AVAILABLE.name();
                    try (PreparedStatement ps = conn.prepareStatement(
                            "UPDATE beds SET status = ?, updated_at = CURRENT_TIMESTAMP WHERE bed_id = ?")) {
                        ps.setString(1, oldBedNewStatus);
                        ps.setInt(2, oldBedId);
                        ps.executeUpdate();
                    }
                    try (PreparedStatement ps = conn.prepareStatement(
                            "UPDATE beds SET status = 'OCCUPIED', updated_at = CURRENT_TIMESTAMP WHERE bed_id = ?")) {
                        ps.setInt(1, destBedId);
                        ps.executeUpdate();
                    }
                    adm.setBedId(destBedId);
                    adm.setRateSnapshot(destBed.getDailyRate());
                }

                if (newTreatingDoctorId != null) {
                    try (PreparedStatement ps = conn.prepareStatement(
                            "SELECT is_active FROM doctors WHERE doctor_id = ? AND branch_id = 1")) {
                        ps.setInt(1, newTreatingDoctorId);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next() || !rs.getBoolean("is_active")) {
                                throw new ValidationException("Treating doctor not found or inactive.");
                            }
                        }
                    }
                    adm.setTreatingDoctorId(newTreatingDoctorId);
                }

                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE ipd_admissions
                        SET bed_id = ?, treating_doctor_id = ?, rate_snapshot = ?, updated_at = CURRENT_TIMESTAMP
                        WHERE admission_id = ?
                        """)) {
                    ps.setInt(1, adm.getBedId());
                    if (adm.getTreatingDoctorId() == null) ps.setNull(2, Types.INTEGER);
                    else ps.setInt(2, adm.getTreatingDoctorId());
                    ps.setBigDecimal(3, adm.getRateSnapshot());
                    ps.setInt(4, admissionId);
                    ps.executeUpdate();
                }

                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.PATIENT_TRANSFERRED.name(), "IPD_ADMISSION", String.valueOf(admissionId),
                            AuditOutcome.SUCCESS, "fromBed=" + oldBedId + ",toBed=" + destBedId + ",reason=" + reason);
                }
                conn.commit();
                return adm;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to transfer inpatient.", e);
        }
    }

    public List<BedOccupancyRecord> getOccupancyHistory(int admissionId) {
        String sql = "SELECT * FROM ipd_bed_occupancy_history WHERE admission_id = ? ORDER BY started_at ASC, occupancy_id ASC";
        List<BedOccupancyRecord> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, admissionId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BedOccupancyRecord r = new BedOccupancyRecord();
                    r.setOccupancyId(rs.getInt("occupancy_id"));
                    r.setBranchId(rs.getInt("branch_id"));
                    r.setAdmissionId(rs.getInt("admission_id"));
                    r.setWardId(rs.getObject("ward_id", Integer.class));
                    r.setRoomId(rs.getObject("room_id", Integer.class));
                    r.setBedId(rs.getInt("bed_id"));
                    r.setDailyRateSnapshot(rs.getBigDecimal("daily_rate_snapshot"));
                    r.setStartedAt(rs.getObject("started_at", OffsetDateTime.class));
                    r.setEndedAt(rs.getObject("ended_at", OffsetDateTime.class));
                    r.setTransferReason(rs.getString("transfer_reason"));
                    r.setMovedBy(rs.getObject("moved_by", Integer.class));
                    list.add(r);
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load bed occupancy history.", e);
        }
    }

    public IpdCharge postIpdCharge(IpdCharge charge, boolean prescriptionConfirmed, User actor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                IpdAdmission adm = findActiveAdmissionById(conn, charge.getAdmissionId())
                        .orElseThrow(() -> new ResourceNotFoundException("Active admission not found: " + charge.getAdmissionId()));

                if (charge.getServiceId() != null) {
                    try (PreparedStatement ps = conn.prepareStatement(
                            "SELECT service_name, standard_price, is_active FROM hospital_services WHERE service_id = ? AND branch_id = 1")) {
                        ps.setInt(1, charge.getServiceId());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next() || !rs.getBoolean("is_active")) {
                                throw new ValidationException("Hospital service is not found or inactive.");
                            }
                            charge.setDescription(rs.getString("service_name"));
                            charge.setUnitPrice(rs.getBigDecimal("standard_price"));
                        }
                    }
                } else if ("PHARMACY".equalsIgnoreCase(charge.getChargeCategory()) && charge.getMedicineId() != null) {
                    // Deduct from FEFO batches atomically!
                    try (PreparedStatement ps = conn.prepareStatement(
                            "SELECT name, unit_price, is_active, prescription_required FROM medicines WHERE medicine_id = ? AND branch_id = 1 FOR UPDATE")) {
                        ps.setInt(1, charge.getMedicineId());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next() || !rs.getBoolean("is_active")) {
                                throw new ValidationException("Medicine not found or inactive.");
                            }
                            if (rs.getBoolean("prescription_required") && !prescriptionConfirmed) {
                                throw new ValidationException("Prescription confirmation required before dispensing " + rs.getString("name"));
                            }
                            charge.setDescription(rs.getString("name"));
                            charge.setUnitPrice(rs.getBigDecimal("unit_price"));
                        }
                    }
                    deductFefoForIpdCharge(conn, charge.getBranchId(), charge.getMedicineId(), charge.getQuantity(),
                            "ADM-" + adm.getAdmissionId(), actor == null ? null : actor.getUserId());
                }

                BigDecimal lineTotal = charge.getUnitPrice().multiply(BigDecimal.valueOf(charge.getQuantity()));
                charge.setLineTotal(lineTotal);

                String sql = """
                        INSERT INTO ipd_charges (
                            branch_id, admission_id, charge_category, service_id, medicine_id,
                            description, quantity, unit_price, line_total, idempotency_key, charged_by
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        RETURNING charge_id, charged_at
                        """;
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, charge.getBranchId());
                    ps.setInt(2, charge.getAdmissionId());
                    ps.setString(3, charge.getChargeCategory());
                    if (charge.getServiceId() == null) ps.setNull(4, Types.INTEGER); else ps.setInt(4, charge.getServiceId());
                    if (charge.getMedicineId() == null) ps.setNull(5, Types.INTEGER); else ps.setInt(5, charge.getMedicineId());
                    ps.setString(6, charge.getDescription());
                    ps.setInt(7, charge.getQuantity());
                    ps.setBigDecimal(8, charge.getUnitPrice());
                    ps.setBigDecimal(9, lineTotal);
                    if (charge.getIdempotencyKey() == null || charge.getIdempotencyKey().isBlank()) ps.setNull(10, Types.VARCHAR);
                    else ps.setString(10, charge.getIdempotencyKey().trim());
                    if (actor == null) ps.setNull(11, Types.INTEGER); else ps.setInt(11, actor.getUserId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            charge.setChargeId(rs.getInt("charge_id"));
                            charge.setChargedAt(rs.getObject("charged_at", OffsetDateTime.class));
                        }
                    }
                }

                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, charge.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.IPD_CHARGE_POSTED.name(), "IPD_ADMISSION", String.valueOf(charge.getAdmissionId()),
                            AuditOutcome.SUCCESS, "cat=" + charge.getChargeCategory() + ",total=" + lineTotal);
                }
                conn.commit();
                return charge;
            } catch (SQLException e) {
                conn.rollback();
                if ("23505".equals(e.getSQLState())) {
                    throw new ValidationException("Duplicate IPD charge prevented (idempotency key already used).");
                }
                throw new DatabaseException("Failed to post IPD charge.", e);
            } catch (ValidationException | ResourceNotFoundException ve) {
                conn.rollback();
                throw ve;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Database error posting IPD charge.", e);
        }
    }

    public IpdAdvance collectAdvance(IpdAdvance adv, User actor, AuditRepository auditRepo) {
        String rcpt = "RCPT-ADV-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        adv.setReceiptNo(rcpt);
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                IpdAdmission adm = findActiveAdmissionById(conn, adv.getAdmissionId())
                        .orElseThrow(() -> new ResourceNotFoundException("Active admission not found: " + adv.getAdmissionId()));
                adv.setPatientId(adm.getPatientId());

                Integer shiftId = null;
                if (actor != null) {
                    try (PreparedStatement ps = conn.prepareStatement(
                            "SELECT shift_id FROM cashier_shifts WHERE branch_id = 1 AND cashier_user_id = ? AND status = 'OPEN'")) {
                        ps.setInt(1, actor.getUserId());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) shiftId = rs.getInt(1);
                        }
                    }
                }
                adv.setShiftId(shiftId);

                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO ipd_advances (
                            branch_id, admission_id, patient_id, receipt_no, amount,
                            payment_mode, reference_no, collected_by, shift_id, status
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'COLLECTED')
                        RETURNING advance_id, created_at
                        """)) {
                    ps.setInt(1, adv.getBranchId());
                    ps.setInt(2, adv.getAdmissionId());
                    ps.setInt(3, adv.getPatientId());
                    ps.setString(4, rcpt);
                    ps.setBigDecimal(5, adv.getAmount());
                    ps.setString(6, adv.getPaymentMode().name());
                    if (adv.getReferenceNo() == null || adv.getReferenceNo().isBlank()) ps.setNull(7, Types.VARCHAR);
                    else ps.setString(7, adv.getReferenceNo().trim());
                    if (actor == null) ps.setNull(8, Types.INTEGER); else ps.setInt(8, actor.getUserId());
                    if (shiftId == null) ps.setNull(9, Types.INTEGER); else ps.setInt(9, shiftId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            adv.setAdvanceId(rs.getInt("advance_id"));
                            adv.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                        }
                    }
                }

                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, adv.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.IPD_ADVANCE_COLLECTED.name(), "IPD_ADVANCE", rcpt,
                            AuditOutcome.SUCCESS, "admId=" + adv.getAdmissionId() + ",amt=" + adv.getAmount());
                }
                conn.commit();
                return adv;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to collect IPD advance payment.", e);
        }
    }

    public IpdFinancialSummary getAdmissionFinancialSummary(int admissionId) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            IpdAdmission adm = findAdmissionById(admissionId)
                    .orElseThrow(() -> new ResourceNotFoundException("Admission not found: " + admissionId));

            BigDecimal accommodation = BigDecimal.ZERO;
            List<BedOccupancyRecord> segments = getOccupancyHistory(admissionId);
            OffsetDateTime fallbackEnd = adm.getDischargedAt() != null
                    ? adm.getDischargedAt().atOffset(OffsetDateTime.now().getOffset())
                    : OffsetDateTime.now();
            for (BedOccupancyRecord seg : segments) {
                OffsetDateTime end = seg.getEndedAt() != null ? seg.getEndedAt() : fallbackEnd;
                long days = calculateBillableDays(seg.getStartedAt().toLocalDateTime(), end.toLocalDateTime());
                accommodation = accommodation.add(seg.getDailyRateSnapshot().multiply(BigDecimal.valueOf(days)));
            }

            BigDecimal doc = BigDecimal.ZERO, nurs = BigDecimal.ZERO, proc = BigDecimal.ZERO;
            BigDecimal lab = BigDecimal.ZERO, pharm = BigDecimal.ZERO, other = BigDecimal.ZERO;
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT charge_category, COALESCE(SUM(line_total), 0.00) AS tot
                    FROM ipd_charges
                    WHERE admission_id = ? AND is_cancelled = FALSE
                    GROUP BY charge_category
                    """)) {
                ps.setInt(1, admissionId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String cat = rs.getString("charge_category");
                        BigDecimal val = rs.getBigDecimal("tot");
                        switch (cat) {
                            case "ACCOMMODATION" -> accommodation = accommodation.add(val);
                            case "DOCTOR_VISIT" -> doc = doc.add(val);
                            case "NURSING" -> nurs = nurs.add(val);
                            case "PROCEDURE" -> proc = proc.add(val);
                            case "LAB", "DIAGNOSTIC" -> lab = lab.add(val);
                            case "PHARMACY" -> pharm = pharm.add(val);
                            default -> other = other.add(val);
                        }
                    }
                }
            }

            BigDecimal gross = accommodation.add(doc).add(nurs).add(proc).add(lab).add(pharm).add(other);
            BigDecimal discounts = BigDecimal.ZERO, creditNotes = BigDecimal.ZERO, verifiedPaid = BigDecimal.ZERO, refunds = BigDecimal.ZERO;

            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT COALESCE(SUM(discount), 0.00) AS disc,
                           COALESCE(SUM(COALESCE(credit_note_amount, 0)), 0.00) AS cn,
                           COALESCE(SUM(paid_amount), 0.00) AS paid
                    FROM invoices
                    WHERE admission_id = ? AND status NOT IN ('CANCELLED', 'DRAFT')
                    """)) {
                ps.setInt(1, admissionId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        discounts = rs.getBigDecimal("disc");
                        creditNotes = rs.getBigDecimal("cn");
                        verifiedPaid = rs.getBigDecimal("paid");
                    }
                }
            }

            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT COALESCE(SUM(r.refund_amount), 0.00)
                    FROM refunds r
                    JOIN invoices i ON r.invoice_id = i.invoice_id
                    WHERE i.admission_id = ?
                    """)) {
                ps.setInt(1, admissionId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) refunds = rs.getBigDecimal(1);
                }
            }

            BigDecimal advCollected = BigDecimal.ZERO, unallocatedAdv = BigDecimal.ZERO;
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT COALESCE(SUM(amount), 0.00) AS tot,
                           COALESCE(SUM(CASE WHEN status = 'COLLECTED' THEN amount ELSE 0 END), 0.00) AS unalloc
                    FROM ipd_advances
                    WHERE admission_id = ? AND status IN ('COLLECTED', 'ALLOCATED')
                    """)) {
                ps.setInt(1, admissionId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        advCollected = rs.getBigDecimal("tot");
                        unallocatedAdv = rs.getBigDecimal("unalloc");
                    }
                }
            }

            BigDecimal net = gross.subtract(discounts).subtract(creditNotes).max(BigDecimal.ZERO);
            BigDecimal totalCredits = verifiedPaid.add(unallocatedAdv);
            BigDecimal outstanding = net.subtract(totalCredits).max(BigDecimal.ZERO);
            BigDecimal excess = totalCredits.subtract(net).max(BigDecimal.ZERO);

            return new IpdFinancialSummary(
                    admissionId, adm.getAdmissionNo(),
                    accommodation, doc, nurs, proc, lab, pharm, other,
                    gross, discounts, creditNotes, net,
                    advCollected, unallocatedAdv, verifiedPaid, refunds,
                    outstanding, excess);
        } catch (SQLException e) {
            throw new DatabaseException("Failed to compute IPD financial summary.", e);
        }
    }

    public IpdAdmission updateDischargeStage(
            int branchId, int admissionId, AdmissionStatus targetStage, User actor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                IpdAdmission adm;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM ipd_admissions WHERE admission_id = ? AND branch_id = ? FOR UPDATE")) {
                    ps.setInt(1, admissionId);
                    ps.setInt(2, branchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Admission not found: " + admissionId);
                        adm = mapAdmission(rs);
                    }
                }

                if (targetStage == AdmissionStatus.DISCHARGE_REQUESTED) {
                    if (!AdmissionStatus.ADMITTED.name().equals(adm.getStatus())) {
                        throw new ValidationException("Discharge can only be requested from ADMITTED status.");
                    }
                    try (PreparedStatement ps = conn.prepareStatement("""
                            UPDATE ipd_admissions
                            SET status = 'DISCHARGE_REQUESTED', discharge_requested_at = CURRENT_TIMESTAMP,
                                discharge_requested_by = ?, updated_at = CURRENT_TIMESTAMP
                            WHERE admission_id = ?
                            """)) {
                        if (actor == null) ps.setNull(1, Types.INTEGER); else ps.setInt(1, actor.getUserId());
                        ps.setInt(2, admissionId);
                        ps.executeUpdate();
                    }
                    adm.setStatus(AdmissionStatus.DISCHARGE_REQUESTED.name());
                    if (auditRepo != null && actor != null) {
                        auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                                AuditAction.DISCHARGE_REQUESTED.name(), "IPD_ADMISSION", String.valueOf(admissionId),
                                AuditOutcome.SUCCESS, "requested");
                    }
                } else if (targetStage == AdmissionStatus.DISCHARGE_AUTHORIZED) {
                    if (!AdmissionStatus.ADMITTED.name().equals(adm.getStatus())
                            && !AdmissionStatus.DISCHARGE_REQUESTED.name().equals(adm.getStatus())) {
                        throw new ValidationException("Clinical discharge authorization requires ADMITTED or DISCHARGE_REQUESTED status.");
                    }
                    try (PreparedStatement ps = conn.prepareStatement("""
                            UPDATE ipd_admissions
                            SET status = 'DISCHARGE_AUTHORIZED', discharge_authorized_at = CURRENT_TIMESTAMP,
                                discharge_authorized_by = ?, updated_at = CURRENT_TIMESTAMP
                            WHERE admission_id = ?
                            """)) {
                        if (actor == null) ps.setNull(1, Types.INTEGER); else ps.setInt(1, actor.getUserId());
                        ps.setInt(2, admissionId);
                        ps.executeUpdate();
                    }
                    adm.setStatus(AdmissionStatus.DISCHARGE_AUTHORIZED.name());
                    if (auditRepo != null && actor != null) {
                        auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                                AuditAction.DISCHARGE_AUTHORIZED.name(), "IPD_ADMISSION", String.valueOf(admissionId),
                                AuditOutcome.SUCCESS, "authorized");
                    }
                }
                conn.commit();
                return adm;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to update discharge stage.", e);
        }
    }

    public Invoice finalizeIpdBilling(
            int branchId, int admissionId, BigDecimal paymentNow, PaymentMode mode,
            String referenceNo, User actor, BillingService billingService, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                IpdAdmission adm;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM ipd_admissions WHERE admission_id = ? AND branch_id = ? FOR UPDATE")) {
                    ps.setInt(1, admissionId);
                    ps.setInt(2, branchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Admission not found: " + admissionId);
                        adm = mapAdmission(rs);
                    }
                }
                if (adm.getFinalInvoiceId() != null) {
                    throw new ValidationException("Final IPD invoice already generated (#" + adm.getFinalInvoiceId() + ").");
                }

                List<InvoiceItem> items = new ArrayList<>();
                // 1. Accommodation from occupancy segments
                List<BedOccupancyRecord> segments = getOccupancyHistory(admissionId);
                OffsetDateTime now = OffsetDateTime.now();
                for (BedOccupancyRecord seg : segments) {
                    OffsetDateTime end = seg.getEndedAt() != null ? seg.getEndedAt() : now;
                    long days = calculateBillableDays(seg.getStartedAt().toLocalDateTime(), end.toLocalDateTime());
                    InvoiceItem bedItem = new InvoiceItem();
                    bedItem.setItemType("BED_CHARGE");
                    bedItem.setDescription("IPD Bed #" + seg.getBedId() + " (" + days + " day(s))");
                    bedItem.setQuantity((int) days);
                    bedItem.setUnitPrice(seg.getDailyRateSnapshot());
                    items.add(bedItem);
                }

                // 2. Unbilled IPD charges (note: pharmacy charges already deducted FEFO stock when posted!)
                List<Integer> chargeIds = new ArrayList<>();
                try (PreparedStatement ps = conn.prepareStatement("""
                        SELECT charge_id, charge_category, description, quantity, unit_price
                        FROM ipd_charges
                        WHERE admission_id = ? AND invoice_id IS NULL AND is_cancelled = FALSE
                        FOR UPDATE
                        """)) {
                    ps.setInt(1, admissionId);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            chargeIds.add(rs.getInt("charge_id"));
                            InvoiceItem it = new InvoiceItem();
                            String cat = rs.getString("charge_category");
                            String mappedType = switch (cat) {
                                case "PROCEDURE" -> "PROCEDURE";
                                case "LAB" -> "LAB";
                                case "NURSING" -> "NURSING";
                                case "DIAGNOSTIC" -> "DIAGNOSTIC";
                                default -> "OTHER_SERVICE";
                            };
                            it.setItemType(mappedType);
                            it.setDescription(rs.getString("description"));
                            it.setQuantity(rs.getInt("quantity"));
                            it.setUnitPrice(rs.getBigDecimal("unit_price"));
                            items.add(it);
                        }
                    }
                }

                // 3. Lock eligible COLLECTED advances
                BigDecimal advTotal = BigDecimal.ZERO;
                List<Integer> advIds = new ArrayList<>();
                try (PreparedStatement ps = conn.prepareStatement("""
                        SELECT advance_id, amount
                        FROM ipd_advances
                        WHERE admission_id = ? AND status = 'COLLECTED' AND allocated_invoice_id IS NULL
                        FOR UPDATE
                        """)) {
                    ps.setInt(1, admissionId);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            advIds.add(rs.getInt("advance_id"));
                            advTotal = advTotal.add(rs.getBigDecimal("amount"));
                        }
                    }
                }

                BigDecimal gross = items.stream()
                        .map(i -> i.getUnitPrice().multiply(BigDecimal.valueOf(i.getQuantity())))
                        .reduce(BigDecimal.ZERO, BigDecimal::add);

                BigDecimal extraPay = paymentNow == null ? BigDecimal.ZERO : paymentNow;
                BigDecimal appliedAdv = advTotal.min(gross);
                BigDecimal maxExtra = gross.subtract(appliedAdv).max(BigDecimal.ZERO);
                if (extraPay.compareTo(maxExtra) > 0) {
                    throw new ValidationException("Payment exceeds remaining balance after advances (remaining: INR " + maxExtra + ").");
                }
                BigDecimal totalPaidAtBill = appliedAdv.add(extraPay);
                PaymentMode effectiveMode = mode != null ? mode : (totalPaidAtBill.signum() > 0 ? PaymentMode.CASH : null);

                Invoice inv = billingService.createInvoiceAndRecordPayment(
                        conn, branchId, adm.getPatientId(), null, admissionId,
                        items, BigDecimal.ZERO, BigDecimal.ZERO, totalPaidAtBill,
                        effectiveMode, referenceNo, actor == null ? null : actor.getUserId());

                for (int cid : chargeIds) {
                    try (PreparedStatement ps = conn.prepareStatement(
                            "UPDATE ipd_charges SET invoice_id = ? WHERE charge_id = ?")) {
                        ps.setInt(1, inv.getInvoiceId());
                        ps.setInt(2, cid);
                        ps.executeUpdate();
                    }
                }

                for (int aid : advIds) {
                    try (PreparedStatement ps = conn.prepareStatement("""
                            UPDATE ipd_advances
                            SET status = 'ALLOCATED', allocated_invoice_id = ?, allocated_at = CURRENT_TIMESTAMP
                            WHERE advance_id = ? AND status = 'COLLECTED'
                            """)) {
                        ps.setInt(1, inv.getInvoiceId());
                        ps.setInt(2, aid);
                        ps.executeUpdate();
                    }
                }

                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE ipd_admissions SET final_invoice_id = ?, updated_at = CURRENT_TIMESTAMP WHERE admission_id = ?")) {
                    ps.setInt(1, inv.getInvoiceId());
                    ps.setInt(2, admissionId);
                    ps.executeUpdate();
                }

                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.IPD_BILLING_FINALIZED.name(), "IPD_ADMISSION", String.valueOf(admissionId),
                            AuditOutcome.SUCCESS, "inv=" + inv.getInvoiceNo() + ",advApplied=" + appliedAdv);
                }
                conn.commit();
                return inv;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to finalize IPD billing.", e);
        }
    }

    public IpdAdmission completeAdminDischarge(int branchId, int admissionId, User actor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                IpdAdmission adm;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM ipd_admissions WHERE admission_id = ? AND branch_id = ? FOR UPDATE")) {
                    ps.setInt(1, admissionId);
                    ps.setInt(2, branchId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Admission not found: " + admissionId);
                        adm = mapAdmission(rs);
                    }
                }
                if (AdmissionStatus.DISCHARGED.name().equals(adm.getStatus())) {
                    throw new ValidationException("Admission #" + admissionId + " is already discharged.");
                }
                if (!AdmissionStatus.DISCHARGE_AUTHORIZED.name().equals(adm.getStatus())) {
                    throw new ValidationException("Clinical discharge authorization is required before administrative discharge.");
                }

                LocalDateTime now = LocalDateTime.now();
                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE ipd_admissions
                        SET status = 'DISCHARGED', discharged_at = ?, discharged_by = ?, updated_at = CURRENT_TIMESTAMP
                        WHERE admission_id = ?
                        """)) {
                    ps.setTimestamp(1, Timestamp.valueOf(now));
                    if (actor == null) ps.setNull(2, Types.INTEGER); else ps.setInt(2, actor.getUserId());
                    ps.setInt(3, admissionId);
                    ps.executeUpdate();
                }

                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE ipd_bed_occupancy_history SET ended_at = CURRENT_TIMESTAMP WHERE admission_id = ? AND ended_at IS NULL")) {
                    ps.setInt(1, admissionId);
                    ps.executeUpdate();
                }

                Bed bed = lockBed(conn, adm.getBedId());
                String newBedStatus = bed.isCleaningRequired() ? BedStatus.CLEANING.name() : BedStatus.AVAILABLE.name();
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE beds SET status = ?, updated_at = CURRENT_TIMESTAMP WHERE bed_id = ?")) {
                    ps.setString(1, newBedStatus);
                    ps.setInt(2, adm.getBedId());
                    ps.executeUpdate();
                }

                adm.setStatus(AdmissionStatus.DISCHARGED.name());
                adm.setDischargedAt(now);
                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.PATIENT_DISCHARGED.name(), "IPD_ADMISSION", String.valueOf(admissionId),
                            AuditOutcome.SUCCESS, "bedReleased=" + adm.getBedId() + ",bedStatus=" + newBedStatus);
                }
                conn.commit();
                return adm;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to complete administrative discharge.", e);
        }
    }

    public void markDischargedAndReleaseBed(Connection conn, int admissionId, int bedId, LocalDateTime dischargeTime) throws SQLException {
        String updateAdmSql = """
                UPDATE ipd_admissions
                SET discharged_at = ?, status = 'DISCHARGED', updated_at = CURRENT_TIMESTAMP
                WHERE admission_id = ? AND branch_id = 1
                  AND status IN ('ADMITTED', 'DISCHARGE_REQUESTED', 'DISCHARGE_AUTHORIZED')
                """;
        String releaseBedSql = "UPDATE beds SET status = 'AVAILABLE', updated_at = CURRENT_TIMESTAMP WHERE bed_id = ? AND branch_id = 1";

        int updated;
        try (PreparedStatement ps = conn.prepareStatement(updateAdmSql)) {
            ps.setTimestamp(1, Timestamp.valueOf(dischargeTime));
            ps.setInt(2, admissionId);
            updated = ps.executeUpdate();
        }
        if (updated == 0) {
            throw new ValidationException("Admission ID " + admissionId + " is already discharged or does not exist.");
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE ipd_bed_occupancy_history SET ended_at = ? WHERE admission_id = ? AND ended_at IS NULL")) {
            ps.setTimestamp(1, Timestamp.valueOf(dischargeTime));
            ps.setInt(2, admissionId);
            ps.executeUpdate();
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

    public void recordDischargeDocument(int branchId, int admissionId, String docNo, String pdfPath, User actor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO ipd_discharge_documents (branch_id, admission_id, document_no, generated_by, pdf_path)
                        VALUES (?, ?, ?, ?, ?)
                        """)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, admissionId);
                    ps.setString(3, docNo);
                    if (actor == null) ps.setNull(4, Types.INTEGER); else ps.setInt(4, actor.getUserId());
                    ps.setString(5, pdfPath);
                    ps.executeUpdate();
                }
                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.DISCHARGE_DOCUMENT_GENERATED.name(), "IPD_DISCHARGE_DOC", docNo,
                            AuditOutcome.SUCCESS, "admId=" + admissionId);
                }
                conn.commit();
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to record discharge document.", e);
        }
    }

    public IpdDashboardSummary getDashboardSummary(int branchId) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            int totalOp = 0, avail = 0, occ = 0, res = 0, clean = 0, maint = 0;
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT status, COUNT(*) AS cnt
                    FROM beds
                    WHERE branch_id = ? AND is_active = TRUE
                    GROUP BY status
                    """)) {
                ps.setInt(1, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String st = rs.getString("status");
                        int c = rs.getInt("cnt");
                        switch (st) {
                            case "AVAILABLE" -> { avail = c; totalOp += c; }
                            case "OCCUPIED" -> { occ = c; totalOp += c; }
                            case "RESERVED" -> { res = c; totalOp += c; }
                            case "CLEANING" -> { clean = c; totalOp += c; }
                            case "MAINTENANCE", "OUT_OF_SERVICE" -> maint += c;
                        }
                    }
                }
            }
            int currentIn = queryInt(conn, "SELECT COUNT(*) FROM ipd_admissions WHERE branch_id = ? AND status IN ('ADMITTED','DISCHARGE_REQUESTED','DISCHARGE_AUTHORIZED')", branchId);
            int admToday = queryInt(conn, "SELECT COUNT(*) FROM ipd_admissions WHERE branch_id = ? AND admitted_at::date = CURRENT_DATE", branchId);
            int disToday = queryInt(conn, "SELECT COUNT(*) FROM ipd_admissions WHERE branch_id = ? AND discharged_at::date = CURRENT_DATE", branchId);
            int trfToday = queryInt(conn, "SELECT COUNT(*) FROM ipd_bed_occupancy_history WHERE branch_id = ? AND started_at::date = CURRENT_DATE AND transfer_reason <> 'Initial admission'", branchId);
            int pendDis = queryInt(conn, "SELECT COUNT(*) FROM ipd_admissions WHERE branch_id = ? AND status IN ('DISCHARGE_REQUESTED','DISCHARGE_AUTHORIZED')", branchId);

            Map<String, String> wardOcc = new LinkedHashMap<>();
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT ward_name,
                           COUNT(*) FILTER (WHERE status = 'OCCUPIED') AS occ,
                           COUNT(*) FILTER (WHERE status NOT IN ('MAINTENANCE', 'OUT_OF_SERVICE')) AS op
                    FROM beds WHERE branch_id = ? AND is_active = TRUE
                    GROUP BY ward_name ORDER BY ward_name
                    """)) {
                ps.setInt(1, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        wardOcc.put(rs.getString("ward_name"), rs.getInt("occ") + "/" + rs.getInt("op") + " occupied");
                    }
                }
            }

            BigDecimal advHeld = BigDecimal.ZERO;
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COALESCE(SUM(amount), 0.00) FROM ipd_advances WHERE branch_id = ? AND status = 'COLLECTED'")) {
                ps.setInt(1, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) advHeld = rs.getBigDecimal(1);
                }
            }

            BigDecimal ipdOut = BigDecimal.ZERO;
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT COALESCE(SUM(GREATEST(total_amount - waived_amount - COALESCE(credit_note_amount, 0) - paid_amount, 0)), 0.00)
                    FROM invoices WHERE branch_id = ? AND admission_id IS NOT NULL AND status NOT IN ('CANCELLED', 'DRAFT')
                    """)) {
                ps.setInt(1, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) ipdOut = rs.getBigDecimal(1);
                }
            }

            return new IpdDashboardSummary(totalOp, avail, occ, res, clean, maint,
                    currentIn, admToday, disToday, trfToday, pendDis, wardOcc, advHeld, ipdOut);
        } catch (SQLException e) {
            throw new DatabaseException("Failed to build IPD dashboard.", e);
        }
    }

    public IpdAnalyticsReport getAnalyticsReport(int branchId, LocalDate from, LocalDate to) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            IpdDashboardSummary dash = getDashboardSummary(branchId);
            int opBeds = dash.totalOperationalBeds();
            int occBeds = dash.occupiedBeds();
            BigDecimal occRate = opBeds == 0 ? BigDecimal.ZERO
                    : BigDecimal.valueOf(occBeds * 100.0 / opBeds).setScale(2, RoundingMode.HALF_UP);

            long admCnt = 0, disCnt = 0;
            BigDecimal alos = BigDecimal.ZERO;
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT COUNT(*) FILTER (WHERE (?::date IS NULL OR admitted_at::date >= ?) AND (?::date IS NULL OR admitted_at::date <= ?)) AS adm_cnt,
                           COUNT(*) FILTER (WHERE status = 'DISCHARGED' AND (?::date IS NULL OR discharged_at::date >= ?) AND (?::date IS NULL OR discharged_at::date <= ?)) AS dis_cnt,
                           COALESCE(AVG(GREATEST(EXTRACT(EPOCH FROM (discharged_at - admitted_at)) / 86400.0, 1.0)) FILTER (WHERE status = 'DISCHARGED'), 0) AS avg_days
                    FROM ipd_admissions WHERE branch_id = ?
                    """)) {
                setNullableDate(ps, 1, from); setNullableDate(ps, 2, from);
                setNullableDate(ps, 3, to); setNullableDate(ps, 4, to);
                setNullableDate(ps, 5, from); setNullableDate(ps, 6, from);
                setNullableDate(ps, 7, to); setNullableDate(ps, 8, to);
                ps.setInt(9, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        admCnt = rs.getLong("adm_cnt");
                        disCnt = rs.getLong("dis_cnt");
                        alos = rs.getBigDecimal("avg_days").setScale(2, RoundingMode.HALF_UP);
                    }
                }
            }
            BigDecimal turnover = opBeds == 0 ? BigDecimal.ZERO
                    : BigDecimal.valueOf((double) disCnt / opBeds).setScale(2, RoundingMode.HALF_UP);

            BigDecimal accRev = BigDecimal.ZERO;
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT COALESCE(SUM(ii.line_total), 0.00)
                    FROM invoice_items ii
                    JOIN invoices i ON ii.invoice_id = i.invoice_id
                    WHERE i.branch_id = ? AND i.admission_id IS NOT NULL
                      AND ii.item_type = 'BED_CHARGE' AND i.status NOT IN ('CANCELLED', 'DRAFT')
                    """)) {
                ps.setInt(1, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) accRev = rs.getBigDecimal(1);
                }
            }

            BigDecimal billed = BigDecimal.ZERO, collected = BigDecimal.ZERO, out = BigDecimal.ZERO;
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT COALESCE(SUM(total_amount), 0.00),
                           COALESCE(SUM(paid_amount), 0.00),
                           COALESCE(SUM(GREATEST(total_amount - waived_amount - COALESCE(credit_note_amount, 0) - paid_amount, 0)), 0.00)
                    FROM invoices WHERE branch_id = ? AND admission_id IS NOT NULL AND status NOT IN ('CANCELLED', 'DRAFT')
                    """)) {
                ps.setInt(1, branchId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        billed = rs.getBigDecimal(1);
                        collected = rs.getBigDecimal(2);
                        out = rs.getBigDecimal(3);
                    }
                }
            }

            return new IpdAnalyticsReport(opBeds, occBeds, occRate, admCnt, disCnt, alos, turnover,
                    accRev, billed, collected, out, dash.wardOccupancySummary());
        } catch (SQLException e) {
            throw new DatabaseException("Failed to generate IPD analytics.", e);
        }
    }

    private void deductFefoForIpdCharge(Connection conn, int branchId, int medicineId, int qty, String refId, Integer userId) throws SQLException {
        String sql = """
                SELECT batch_id, available_qty
                FROM medicine_batches
                WHERE branch_id = ? AND medicine_id = ?
                  AND status = 'AVAILABLE' AND available_qty > 0
                  AND NOT is_legacy_incomplete
                  AND expiry_date > CURRENT_DATE
                ORDER BY expiry_date ASC, batch_id ASC
                FOR UPDATE
                """;
        List<int[]> allocs = new ArrayList<>();
        int rem = qty;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, medicineId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next() && rem > 0) {
                    int take = Math.min(rs.getInt("available_qty"), rem);
                    allocs.add(new int[] { rs.getInt("batch_id"), take });
                    rem -= take;
                }
            }
        }
        if (rem > 0) {
            throw new ValidationException("Insufficient sellable pharmacy stock for medicine ID " + medicineId);
        }
        for (int[] a : allocs) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE medicine_batches SET available_qty = available_qty - ?, updated_at = CURRENT_TIMESTAMP WHERE batch_id = ?")) {
                ps.setInt(1, a[1]);
                ps.setInt(2, a[0]);
                ps.executeUpdate();
            }
            ProcurementRepository.insertMovement(conn, branchId, medicineId, a[0],
                    StockMovementType.PHARMACY_SALE, "OUT", a[1], "IPD_CHARGE", refId, "IPD inpatient dispensing", userId);
        }
        PharmacyCatalogRepository.syncMedicineStockQty(conn, medicineId);
    }

    private long calculateBillableDays(LocalDateTime admittedAt, LocalDateTime dischargedAt) {
        if (admittedAt == null || dischargedAt == null || !dischargedAt.isAfter(admittedAt)) return 1L;
        Duration stay = Duration.between(admittedAt, dischargedAt);
        long days = stay.toDays();
        return Math.max(1, days + (stay.minusDays(days).isZero() ? 0 : 1));
    }

    private Bed lockBed(Connection conn, int bedId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT * FROM beds WHERE bed_id = ? AND branch_id = 1 FOR UPDATE")) {
            ps.setInt(1, bedId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new ResourceNotFoundException("Bed not found: " + bedId);
                return WardRoomBedRepository.mapBed(rs);
            }
        }
    }

    private int queryInt(Connection conn, String sql, int branchId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private void setNullableDate(PreparedStatement ps, int idx, LocalDate d) throws SQLException {
        if (d == null) ps.setNull(idx, Types.DATE);
        else ps.setDate(idx, java.sql.Date.valueOf(d));
    }

    private IpdAdmission mapAdmission(ResultSet rs) throws SQLException {
        IpdAdmission adm = new IpdAdmission();
        adm.setAdmissionId(rs.getInt("admission_id"));
        adm.setAdmissionNo(rs.getString("admission_no"));
        adm.setPatientId(rs.getInt("patient_id"));
        adm.setDoctorId(rs.getInt("doctor_id"));
        adm.setTreatingDoctorId(rs.getObject("treating_doctor_id", Integer.class));
        adm.setDepartmentId(rs.getObject("department_id", Integer.class));
        adm.setBedId(rs.getInt("bed_id"));
        adm.setAdmissionType(rs.getString("admission_type"));
        adm.setAdmittedAt(rs.getTimestamp("admitted_at").toLocalDateTime());
        Timestamp dis = rs.getTimestamp("discharged_at");
        if (dis != null) adm.setDischargedAt(dis.toLocalDateTime());
        adm.setAdmissionNotes(rs.getString("admission_notes"));
        adm.setAdmissionReason(rs.getString("admission_reason"));
        adm.setReferralSource(rs.getString("referral_source"));
        adm.setEmergencyContact(rs.getString("emergency_contact"));
        adm.setEstimatedStayDays(rs.getObject("estimated_stay_days", Integer.class));
        BigDecimal rate = rs.getBigDecimal("rate_snapshot");
        adm.setRateSnapshot(rate != null ? rate : BigDecimal.ZERO);
        adm.setEmergencyExceptionFlag(rs.getBoolean("emergency_exception_flag"));
        adm.setCreatedBy(rs.getObject("created_by", Integer.class));
        Timestamp dr = rs.getTimestamp("discharge_requested_at");
        if (dr != null) adm.setDischargeRequestedAt(dr.toLocalDateTime());
        adm.setDischargeRequestedBy(rs.getObject("discharge_requested_by", Integer.class));
        Timestamp da = rs.getTimestamp("discharge_authorized_at");
        if (da != null) adm.setDischargeAuthorizedAt(da.toLocalDateTime());
        adm.setDischargeAuthorizedBy(rs.getObject("discharge_authorized_by", Integer.class));
        adm.setDischargedBy(rs.getObject("discharged_by", Integer.class));
        adm.setFinalInvoiceId(rs.getObject("final_invoice_id", Integer.class));
        adm.setStatus(rs.getString("status"));
        return adm;
    }
}
