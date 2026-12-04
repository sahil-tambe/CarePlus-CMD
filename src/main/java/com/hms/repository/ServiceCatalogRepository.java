package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.model.AuditAction;
import com.hms.model.AuditOutcome;
import com.hms.model.HospitalService;
import com.hms.model.User;

import java.math.BigDecimal;
import java.sql.*;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class ServiceCatalogRepository {

    public List<HospitalService> findAll(int branchId, boolean activeOnly) {
        String sql = """
                SELECT * FROM hospital_services
                WHERE branch_id = ? AND (? = FALSE OR is_active = TRUE)
                ORDER BY category, service_name
                """;
        List<HospitalService> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setBoolean(2, activeOnly);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to fetch hospital services.", e);
        }
    }

    public List<HospitalService> search(int branchId, String keyword) {
        String pattern = "%" + keyword.trim() + "%";
        String sql = """
                SELECT * FROM hospital_services
                WHERE branch_id = ?
                  AND (UPPER(service_code) LIKE UPPER(?) OR LOWER(service_name) LIKE LOWER(?) OR LOWER(category) LIKE LOWER(?))
                ORDER BY service_name
                LIMIT 50
                """;
        List<HospitalService> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setString(2, pattern);
            ps.setString(3, pattern);
            ps.setString(4, pattern);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to search hospital services.", e);
        }
    }

    public Optional<HospitalService> findById(int branchId, int serviceId) {
        String sql = "SELECT * FROM hospital_services WHERE branch_id = ? AND service_id = ?";
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, serviceId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to find service ID " + serviceId, e);
        }
    }

    public boolean existsCode(int branchId, String code, Integer excludeServiceId) {
        String sql = """
                SELECT 1 FROM hospital_services
                WHERE branch_id = ? AND UPPER(service_code) = UPPER(?)
                  AND (? IS NULL OR service_id <> ?)
                LIMIT 1
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setString(2, code);
            if (excludeServiceId == null) {
                ps.setNull(3, Types.INTEGER);
                ps.setNull(4, Types.INTEGER);
            } else {
                ps.setInt(3, excludeServiceId);
                ps.setInt(4, excludeServiceId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to check service code uniqueness.", e);
        }
    }

    public HospitalService create(HospitalService svc, User admin, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO hospital_services (
                    branch_id, service_code, service_name, category, description,
                    standard_price, tax_rate_percent, department_id, is_active,
                    effective_from, effective_to, created_at, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, TRUE, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                RETURNING service_id, created_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, svc.getBranchId());
                    ps.setString(2, svc.getServiceCode());
                    ps.setString(3, svc.getServiceName());
                    ps.setString(4, svc.getCategory());
                    setNullableString(ps, 5, svc.getDescription());
                    ps.setBigDecimal(6, svc.getStandardPrice());
                    ps.setBigDecimal(7, svc.getTaxRatePercent());
                    setNullableInt(ps, 8, svc.getDepartmentId());
                    setNullableDate(ps, 9, svc.getEffectiveFrom());
                    setNullableDate(ps, 10, svc.getEffectiveTo());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            svc.setServiceId(rs.getInt("service_id"));
                            svc.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                            svc.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }
                if (admin != null && auditRepo != null) {
                    auditRepo.insert(conn, admin.getBranchId(), admin.getUserId(), admin.getUsername(),
                            AuditAction.SERVICE_CREATED.name(), "SERVICE",
                            String.valueOf(svc.getServiceId()), AuditOutcome.SUCCESS,
                            "code=" + svc.getServiceCode() + ",price=" + svc.getStandardPrice());
                }
                conn.commit();
                return svc;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to create hospital service.", e);
        }
    }

    public boolean updatePrice(
            int branchId, int serviceId, BigDecimal newPrice, BigDecimal taxRate, User admin, AuditRepository auditRepo) {
        String sql = """
                UPDATE hospital_services
                SET standard_price = ?, tax_rate_percent = ?, updated_at = CURRENT_TIMESTAMP
                WHERE branch_id = ? AND service_id = ?
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int updated;
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setBigDecimal(1, newPrice);
                    ps.setBigDecimal(2, taxRate);
                    ps.setInt(3, branchId);
                    ps.setInt(4, serviceId);
                    updated = ps.executeUpdate();
                }
                if (updated == 1 && admin != null && auditRepo != null) {
                    auditRepo.insert(conn, admin.getBranchId(), admin.getUserId(), admin.getUsername(),
                            AuditAction.SERVICE_UPDATED.name(), "SERVICE",
                            String.valueOf(serviceId), AuditOutcome.SUCCESS,
                            "price=" + newPrice + ",tax=" + taxRate);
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
            throw new DatabaseException("Failed to update service price.", e);
        }
    }

    public boolean updateStatus(int branchId, int serviceId, boolean active, User admin, AuditRepository auditRepo) {
        String sql = """
                UPDATE hospital_services
                SET is_active = ?, updated_at = CURRENT_TIMESTAMP
                WHERE branch_id = ? AND service_id = ?
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int updated;
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setBoolean(1, active);
                    ps.setInt(2, branchId);
                    ps.setInt(3, serviceId);
                    updated = ps.executeUpdate();
                }
                if (updated == 1 && admin != null && auditRepo != null) {
                    auditRepo.insert(conn, admin.getBranchId(), admin.getUserId(), admin.getUsername(),
                            AuditAction.SERVICE_STATUS_CHANGED.name(), "SERVICE",
                            String.valueOf(serviceId), AuditOutcome.SUCCESS, "active=" + active);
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
            throw new DatabaseException("Failed to update service status.", e);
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

    private void setNullableDate(PreparedStatement ps, int index, java.time.LocalDate val) throws SQLException {
        if (val == null) {
            ps.setNull(index, Types.DATE);
        } else {
            ps.setDate(index, Date.valueOf(val));
        }
    }

    private HospitalService mapRow(ResultSet rs) throws SQLException {
        HospitalService s = new HospitalService();
        s.setServiceId(rs.getInt("service_id"));
        s.setBranchId(rs.getInt("branch_id"));
        s.setServiceCode(rs.getString("service_code"));
        s.setServiceName(rs.getString("service_name"));
        s.setCategory(rs.getString("category"));
        s.setDescription(rs.getString("description"));
        s.setStandardPrice(rs.getBigDecimal("standard_price"));
        s.setTaxRatePercent(rs.getBigDecimal("tax_rate_percent"));
        s.setDepartmentId(rs.getObject("department_id", Integer.class));
        s.setActive(rs.getBoolean("is_active"));
        Date effFrom = rs.getDate("effective_from");
        if (effFrom != null) s.setEffectiveFrom(effFrom.toLocalDate());
        Date effTo = rs.getDate("effective_to");
        if (effTo != null) s.setEffectiveTo(effTo.toLocalDate());
        s.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        s.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return s;
    }
}
