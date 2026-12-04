package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.model.AuditAction;
import com.hms.model.AuditOutcome;
import com.hms.model.Department;
import com.hms.model.User;

import java.sql.*;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class DepartmentRepository {

    public List<Department> findAll(int branchId, boolean activeOnly) {
        String sql = """
                SELECT department_id, branch_id, code, name, description, is_active, created_at, updated_at
                FROM departments
                WHERE branch_id = ?
                  AND (? = FALSE OR is_active = TRUE)
                ORDER BY department_id
                """;
        List<Department> list = new ArrayList<>();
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
            throw new DatabaseException("Failed to fetch departments.", e);
        }
    }

    public List<Department> search(int branchId, String keyword) {
        String pattern = "%" + keyword.trim() + "%";
        String sql = """
                SELECT department_id, branch_id, code, name, description, is_active, created_at, updated_at
                FROM departments
                WHERE branch_id = ?
                  AND (UPPER(code) LIKE UPPER(?) OR LOWER(name) LIKE LOWER(?))
                ORDER BY department_id
                LIMIT 50
                """;
        List<Department> list = new ArrayList<>();
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setString(2, pattern);
            ps.setString(3, pattern);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new DatabaseException("Failed to search departments.", e);
        }
    }

    public Optional<Department> findById(int branchId, int departmentId) {
        String sql = """
                SELECT department_id, branch_id, code, name, description, is_active, created_at, updated_at
                FROM departments
                WHERE branch_id = ? AND department_id = ?
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, departmentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to find department ID " + departmentId, e);
        }
    }

    public boolean existsCodeOrName(int branchId, String code, String name, Integer excludeDepartmentId) {
        String sql = """
                SELECT 1 FROM departments
                WHERE branch_id = ?
                  AND (UPPER(code) = UPPER(?) OR LOWER(name) = LOWER(?))
                  AND (? IS NULL OR department_id <> ?)
                LIMIT 1
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setString(2, code);
            ps.setString(3, name);
            if (excludeDepartmentId == null) {
                ps.setNull(4, Types.INTEGER);
                ps.setNull(5, Types.INTEGER);
            } else {
                ps.setInt(4, excludeDepartmentId);
                ps.setInt(5, excludeDepartmentId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to check department uniqueness.", e);
        }
    }

    public boolean hasActiveDoctors(int branchId, int departmentId) {
        String sql = """
                SELECT 1 FROM doctors
                WHERE branch_id = ? AND department_id = ? AND is_active = TRUE
                LIMIT 1
                """;
        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, branchId);
            ps.setInt(2, departmentId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to check department doctor dependencies.", e);
        }
    }

    public Department create(Department dept, User admin, AuditRepository auditRepo) {
        String sql = """
                INSERT INTO departments (branch_id, code, name, description, is_active, created_at, updated_at)
                VALUES (?, ?, ?, ?, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                RETURNING department_id, created_at, updated_at
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, dept.getBranchId());
                    ps.setString(2, dept.getCode());
                    ps.setString(3, dept.getName());
                    if (dept.getDescription() == null || dept.getDescription().isBlank()) {
                        ps.setNull(4, Types.VARCHAR);
                    } else {
                        ps.setString(4, dept.getDescription().trim());
                    }
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            dept.setDepartmentId(rs.getInt("department_id"));
                            dept.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
                            dept.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
                        }
                    }
                }
                if (admin != null && auditRepo != null) {
                    auditRepo.insert(conn, admin.getBranchId(), admin.getUserId(), admin.getUsername(),
                            AuditAction.DEPARTMENT_CREATED.name(), "DEPARTMENT",
                            String.valueOf(dept.getDepartmentId()), AuditOutcome.SUCCESS,
                            "code=" + dept.getCode());
                }
                conn.commit();
                return dept;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to create department.", e);
        }
    }

    public boolean update(Department dept, User admin, AuditRepository auditRepo) {
        String sql = """
                UPDATE departments
                SET code = ?, name = ?, description = ?, updated_at = CURRENT_TIMESTAMP
                WHERE branch_id = ? AND department_id = ?
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int updated;
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, dept.getCode());
                    ps.setString(2, dept.getName());
                    if (dept.getDescription() == null || dept.getDescription().isBlank()) {
                        ps.setNull(3, Types.VARCHAR);
                    } else {
                        ps.setString(3, dept.getDescription().trim());
                    }
                    ps.setInt(4, dept.getBranchId());
                    ps.setInt(5, dept.getDepartmentId());
                    updated = ps.executeUpdate();
                }
                if (updated == 1 && admin != null && auditRepo != null) {
                    auditRepo.insert(conn, admin.getBranchId(), admin.getUserId(), admin.getUsername(),
                            AuditAction.DEPARTMENT_UPDATED.name(), "DEPARTMENT",
                            String.valueOf(dept.getDepartmentId()), AuditOutcome.SUCCESS,
                            "code=" + dept.getCode());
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
            throw new DatabaseException("Failed to update department.", e);
        }
    }

    public boolean updateStatus(int branchId, int departmentId, boolean active, User admin, AuditRepository auditRepo) {
        String sql = """
                UPDATE departments
                SET is_active = ?, updated_at = CURRENT_TIMESTAMP
                WHERE branch_id = ? AND department_id = ?
                """;
        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int updated;
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setBoolean(1, active);
                    ps.setInt(2, branchId);
                    ps.setInt(3, departmentId);
                    updated = ps.executeUpdate();
                }
                if (updated == 1 && admin != null && auditRepo != null) {
                    auditRepo.insert(conn, admin.getBranchId(), admin.getUserId(), admin.getUsername(),
                            active ? AuditAction.DEPARTMENT_ACTIVATED.name() : AuditAction.DEPARTMENT_DEACTIVATED.name(),
                            "DEPARTMENT", String.valueOf(departmentId), AuditOutcome.SUCCESS, null);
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
            throw new DatabaseException("Failed to update department status.", e);
        }
    }

    private Department mapRow(ResultSet rs) throws SQLException {
        Department d = new Department();
        d.setDepartmentId(rs.getInt("department_id"));
        d.setBranchId(rs.getInt("branch_id"));
        d.setCode(rs.getString("code"));
        d.setName(rs.getString("name"));
        d.setDescription(rs.getString("description"));
        d.setActive(rs.getBoolean("is_active"));
        d.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        d.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return d;
    }
}
