package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ResourceNotFoundException;
import com.hms.exception.ValidationException;
import com.hms.model.*;

import java.math.BigDecimal;
import java.sql.*;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

public class WardRoomBedRepository {

    public Ward createWard(Ward w, User actor, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO wards (branch_id, ward_code, ward_name, department_id, ward_category, description, is_active)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                RETURNING ward_id, created_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, w.getBranchId());
                    ps.setString(2, w.getWardCode().trim().toUpperCase());
                    ps.setString(3, w.getWardName().trim());
                    if (w.getDepartmentId() == null) ps.setNull(4, Types.INTEGER);
                    else ps.setInt(4, w.getDepartmentId());
                    ps.setString(5, w.getWardCategory().trim().toUpperCase());
                    if (w.getDescription() == null || w.getDescription().isBlank()) ps.setNull(6, Types.VARCHAR);
                    else ps.setString(6, w.getDescription().trim());
                    ps.setBoolean(7, w.isActive());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            w.setWardId(rs.getInt("ward_id"));
                            w.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                            w.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }
                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, w.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.WARD_CREATED.name(), "WARD", w.getWardCode(),
                            AuditOutcome.SUCCESS, "name=" + w.getWardName());
                }
                conn.commit();
                return w;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                if (e instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                    throw new ValidationException("Duplicate ward code or ward name.");
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to create ward.", e);
        }
    }

    public Ward updateWard(Ward w, User actor, AuditRepository auditRepo) {
        String sql = """
                UPDATE wards
                SET ward_name = ?, department_id = ?, ward_category = ?, description = ?, is_active = ?, updated_at = CURRENT_TIMESTAMP
                WHERE ward_id = ? AND branch_id = ?
                RETURNING updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, w.getWardName().trim());
                    if (w.getDepartmentId() == null) ps.setNull(2, Types.INTEGER);
                    else ps.setInt(2, w.getDepartmentId());
                    ps.setString(3, w.getWardCategory().trim().toUpperCase());
                    if (w.getDescription() == null || w.getDescription().isBlank()) ps.setNull(4, Types.VARCHAR);
                    else ps.setString(4, w.getDescription().trim());
                    ps.setBoolean(5, w.isActive());
                    ps.setInt(6, w.getWardId());
                    ps.setInt(7, w.getBranchId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Ward not found.");
                        w.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                    }
                }
                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, w.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.WARD_UPDATED.name(), "WARD", String.valueOf(w.getWardId()),
                            AuditOutcome.SUCCESS, "active=" + w.isActive());
                }
                conn.commit();
                return w;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                if (e instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                    throw new ValidationException("Duplicate ward name.");
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to update ward.", e);
        }
    }

    public List<Ward> findWards(int branchId, boolean includeInactive) {
        String sql = includeInactive
                ? "SELECT * FROM wards WHERE branch_id = ? ORDER BY ward_name"
                : "SELECT * FROM wards WHERE branch_id = ? AND is_active = TRUE ORDER BY ward_name";
        List<Ward> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapWard(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load wards.", e);
        }
    }

    public Room createRoom(Room r, User actor, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO rooms (branch_id, ward_id, room_number, room_category, capacity, standard_charge, is_active)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                RETURNING room_id, created_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, r.getBranchId());
                    ps.setInt(2, r.getWardId());
                    ps.setString(3, r.getRoomNumber().trim().toUpperCase());
                    ps.setString(4, r.getRoomCategory().trim().toUpperCase());
                    ps.setInt(5, r.getCapacity());
                    ps.setBigDecimal(6, r.getStandardCharge());
                    ps.setBoolean(7, r.isActive());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            r.setRoomId(rs.getInt("room_id"));
                            r.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                            r.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }
                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, r.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.ROOM_CREATED.name(), "ROOM", r.getRoomNumber(),
                            AuditOutcome.SUCCESS, "wardId=" + r.getWardId());
                }
                conn.commit();
                return r;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                if (e instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                    throw new ValidationException("Duplicate room number in this ward.");
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to create room.", e);
        }
    }

    public List<Room> findRoomsByWard(int branchId, Integer wardId) {
        String sql = wardId == null
                ? "SELECT * FROM rooms WHERE branch_id = ? ORDER BY ward_id, room_number"
                : "SELECT * FROM rooms WHERE branch_id = ? AND ward_id = ? ORDER BY room_number";
        List<Room> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            if (wardId != null) ps.setInt(2, wardId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapRoom(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load rooms.", e);
        }
    }

    public Bed registerBed(Bed b, User actor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                String wardName = b.getWardName();
                if (b.getWardId() != null) {
                    try (PreparedStatement ps = conn.prepareStatement(
                            "SELECT ward_name FROM wards WHERE ward_id = ? AND branch_id = ?")) {
                        ps.setInt(1, b.getWardId());
                        ps.setInt(2, b.getBranchId());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) throw new ResourceNotFoundException("Ward not found.");
                            wardName = rs.getString("ward_name");
                        }
                    }
                }
                b.setWardName(wardName);
                String sql = """
                        INSERT INTO beds (branch_id, ward_id, room_id, ward_name, bed_number, bed_category, daily_rate, status, is_active, cleaning_required)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        RETURNING bed_id, updated_at
                        """;
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, b.getBranchId());
                    if (b.getWardId() == null) ps.setNull(2, Types.INTEGER); else ps.setInt(2, b.getWardId());
                    if (b.getRoomId() == null) ps.setNull(3, Types.INTEGER); else ps.setInt(3, b.getRoomId());
                    ps.setString(4, wardName);
                    ps.setString(5, b.getBedNumber().trim().toUpperCase());
                    ps.setString(6, b.getBedCategory() == null ? "GENERAL" : b.getBedCategory().trim().toUpperCase());
                    ps.setBigDecimal(7, b.getDailyRate());
                    ps.setString(8, b.getStatus() == null ? BedStatus.AVAILABLE.name() : b.getStatus());
                    ps.setBoolean(9, b.isActive());
                    ps.setBoolean(10, b.isCleaningRequired());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            b.setBedId(rs.getInt("bed_id"));
                            b.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }
                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, b.getBranchId(), actor.getUserId(), actor.getUsername(),
                            AuditAction.BED_REGISTERED.name(), "BED", b.getBedNumber(),
                            AuditOutcome.SUCCESS, "ward=" + wardName + ",rate=" + b.getDailyRate());
                }
                conn.commit();
                return b;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                if (e instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                    throw new ValidationException("Duplicate bed number in this ward.");
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to register bed.", e);
        }
    }

    public Bed updateBedOperationalState(
            int branchId, int bedId, BigDecimal newRate, BedStatus newStatus,
            Boolean active, boolean cleaningConfirmed, User actor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Bed current;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM beds WHERE branch_id = ? AND bed_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, bedId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Bed not found.");
                        current = mapBed(rs);
                    }
                }
                if ("OCCUPIED".equals(current.getStatus()) && active != null && !active) {
                    throw new ValidationException("Cannot deactivate an occupied bed.");
                }
                if ("OCCUPIED".equals(current.getStatus()) && newStatus != null && newStatus != BedStatus.OCCUPIED) {
                    throw new ValidationException("Cannot manually change status of an occupied bed; transfer or discharge patient first.");
                }
                if ("CLEANING".equals(current.getStatus()) && newStatus == BedStatus.AVAILABLE && !cleaningConfirmed) {
                    throw new ValidationException("Bed cleaning must be explicitly confirmed before marking AVAILABLE.");
                }

                BigDecimal rate = newRate != null ? newRate : current.getDailyRate();
                String status = newStatus != null ? newStatus.name() : current.getStatus();
                boolean isAct = active != null ? active : current.isActive();

                try (PreparedStatement ps = conn.prepareStatement("""
                        UPDATE beds
                        SET daily_rate = ?, status = ?, is_active = ?, updated_at = CURRENT_TIMESTAMP
                        WHERE bed_id = ? AND branch_id = ?
                        """)) {
                    ps.setBigDecimal(1, rate);
                    ps.setString(2, status);
                    ps.setBoolean(3, isAct);
                    ps.setInt(4, bedId);
                    ps.setInt(5, branchId);
                    ps.executeUpdate();
                }

                current.setDailyRate(rate);
                current.setStatus(status);
                current.setActive(isAct);

                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.BED_STATUS_CHANGED.name(), "BED", String.valueOf(bedId),
                            AuditOutcome.SUCCESS, "status=" + status + ",rate=" + rate + ",active=" + isAct);
                }
                conn.commit();
                return current;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to update bed.", e);
        }
    }

    public BedReservation reserveBed(
            int branchId, int bedId, int patientId, OffsetDateTime expiresAt,
            String notes, User actor, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                releaseExpiredReservationsInternal(conn, branchId, auditRepo);

                Bed bed;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT * FROM beds WHERE branch_id = ? AND bed_id = ? FOR UPDATE")) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, bedId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new ResourceNotFoundException("Bed not found.");
                        bed = mapBed(rs);
                    }
                }
                if (!bed.isActive() || !BedStatus.AVAILABLE.name().equals(bed.getStatus())) {
                    throw new ValidationException("Bed " + bed.getBedNumber() + " is not available for reservation (status=" + bed.getStatus() + ").");
                }

                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE beds SET status = 'RESERVED', updated_at = CURRENT_TIMESTAMP WHERE bed_id = ?")) {
                    ps.setInt(1, bedId);
                    ps.executeUpdate();
                }

                BedReservation res = new BedReservation();
                res.setBranchId(branchId);
                res.setBedId(bedId);
                res.setPatientId(patientId);
                res.setReservedBy(actor == null ? null : actor.getUserId());
                res.setExpiresAt(expiresAt);
                res.setStatus("ACTIVE");
                res.setNotes(notes);

                try (PreparedStatement ps = conn.prepareStatement("""
                        INSERT INTO bed_reservations (branch_id, bed_id, patient_id, reserved_by, expires_at, status, notes)
                        VALUES (?, ?, ?, ?, ?, 'ACTIVE', ?)
                        RETURNING reservation_id, reserved_at
                        """)) {
                    ps.setInt(1, branchId);
                    ps.setInt(2, bedId);
                    ps.setInt(3, patientId);
                    if (actor == null) ps.setNull(4, Types.INTEGER); else ps.setInt(4, actor.getUserId());
                    ps.setObject(5, expiresAt);
                    if (notes == null || notes.isBlank()) ps.setNull(6, Types.VARCHAR); else ps.setString(6, notes.trim());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            res.setReservationId(rs.getInt("reservation_id"));
                            res.setReservedAt(rs.getObject("reserved_at", OffsetDateTime.class));
                        }
                    }
                }

                if (auditRepo != null && actor != null) {
                    auditRepo.insert(conn, branchId, actor.getUserId(), actor.getUsername(),
                            AuditAction.BED_RESERVED.name(), "BED", String.valueOf(bedId),
                            AuditOutcome.SUCCESS, "resId=" + res.getReservationId() + ",patientId=" + patientId);
                }
                conn.commit();
                return res;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                if (e instanceof SQLException sqlEx && "23505".equals(sqlEx.getSQLState())) {
                    throw new ValidationException("Bed already has an active reservation.");
                }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to reserve bed.", e);
        }
    }

    public int releaseExpiredReservations(int branchId, AuditRepository auditRepo) {
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int count = releaseExpiredReservationsInternal(conn, branchId, auditRepo);
                conn.commit();
                return count;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to release expired reservations.", e);
        }
    }

    public static int releaseExpiredReservationsInternal(Connection conn, int branchId, AuditRepository auditRepo) throws SQLException {
        List<int[]> expired = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("""
                SELECT reservation_id, bed_id
                FROM bed_reservations
                WHERE branch_id = ? AND status = 'ACTIVE' AND expires_at <= CURRENT_TIMESTAMP
                FOR UPDATE
                """)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) expired.add(new int[] { rs.getInt("reservation_id"), rs.getInt("bed_id") });
            }
        }
        for (int[] row : expired) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE bed_reservations SET status = 'EXPIRED' WHERE reservation_id = ?")) {
                ps.setInt(1, row[0]);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE beds SET status = 'AVAILABLE', updated_at = CURRENT_TIMESTAMP WHERE bed_id = ? AND status = 'RESERVED'")) {
                ps.setInt(1, row[1]);
                ps.executeUpdate();
            }
            if (auditRepo != null) {
                auditRepo.insert(conn, branchId, null, "SYSTEM",
                        AuditAction.BED_RESERVATION_RELEASED.name(), "BED", String.valueOf(row[1]),
                        AuditOutcome.SUCCESS, "expiredResId=" + row[0]);
            }
        }
        return expired.size();
    }

    public List<Bed> findAllBeds(int branchId, boolean onlyAvailable) {
        String sql = onlyAvailable
                ? "SELECT * FROM beds WHERE branch_id = ? AND is_active = TRUE AND status = 'AVAILABLE' ORDER BY ward_name, bed_number"
                : "SELECT * FROM beds WHERE branch_id = ? ORDER BY ward_name, bed_number";
        List<Bed> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapBed(rs));
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to load beds.", e);
        }
    }

    private Ward mapWard(ResultSet rs) throws SQLException {
        Ward w = new Ward();
        w.setWardId(rs.getInt("ward_id"));
        w.setBranchId(rs.getInt("branch_id"));
        w.setWardCode(rs.getString("ward_code"));
        w.setWardName(rs.getString("ward_name"));
        w.setDepartmentId(rs.getObject("department_id", Integer.class));
        w.setWardCategory(rs.getString("ward_category"));
        w.setDescription(rs.getString("description"));
        w.setActive(rs.getBoolean("is_active"));
        w.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        w.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return w;
    }

    private Room mapRoom(ResultSet rs) throws SQLException {
        Room r = new Room();
        r.setRoomId(rs.getInt("room_id"));
        r.setBranchId(rs.getInt("branch_id"));
        r.setWardId(rs.getInt("ward_id"));
        r.setRoomNumber(rs.getString("room_number"));
        r.setRoomCategory(rs.getString("room_category"));
        r.setCapacity(rs.getInt("capacity"));
        r.setStandardCharge(rs.getBigDecimal("standard_charge"));
        r.setActive(rs.getBoolean("is_active"));
        r.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        r.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return r;
    }

    public static Bed mapBed(ResultSet rs) throws SQLException {
        Bed b = new Bed();
        b.setBedId(rs.getInt("bed_id"));
        b.setBranchId(rs.getInt("branch_id"));
        b.setWardId(rs.getObject("ward_id", Integer.class));
        b.setRoomId(rs.getObject("room_id", Integer.class));
        b.setWardName(rs.getString("ward_name"));
        b.setBedNumber(rs.getString("bed_number"));
        b.setBedCategory(rs.getString("bed_category"));
        b.setDailyRate(rs.getBigDecimal("daily_rate"));
        b.setStatus(rs.getString("status"));
        b.setActive(rs.getBoolean("is_active"));
        b.setCleaningRequired(rs.getBoolean("cleaning_required"));
        b.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return b;
    }
}
