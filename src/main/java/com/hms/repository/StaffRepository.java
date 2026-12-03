package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.exception.ValidationException;
import com.hms.model.Role;
import com.hms.model.StaffSummary;

import java.sql.*;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class StaffRepository {

    private static final String STAFF_COLUMNS = """
            user_id, branch_id, username,
            full_name, role, is_active,
            must_change_password,
            created_at, last_login_at
            """;

    public List<StaffSummary> findAll(int branchId) {

        String sql = "SELECT " + STAFF_COLUMNS
                + " FROM users WHERE branch_id = ?"
                + " ORDER BY user_id";

        List<StaffSummary> employees = new ArrayList<>();

        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, branchId);

            try (ResultSet rs = ps.executeQuery()) {

                while (rs.next()) {
                    employees.add(mapRow(rs));
                }
            }

            return employees;

        } catch (SQLException e) {

            throw new DatabaseException(
                    "Failed to retrieve employees.", e);
        }
    }

    public Optional<StaffSummary> findById(
            int branchId, int userId) {

        String sql = "SELECT " + STAFF_COLUMNS
                + " FROM users"
                + " WHERE branch_id = ? AND user_id = ?";

        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, branchId);
            ps.setInt(2, userId);

            try (ResultSet rs = ps.executeQuery()) {

                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }

                return Optional.empty();
            }

        } catch (SQLException e) {

            throw new DatabaseException(
                    "Failed to retrieve employee.", e);
        }
    }

    public boolean usernameExists(String username) {

        String sql = """
                SELECT EXISTS (
                    SELECT 1 FROM users
                    WHERE LOWER(username) = LOWER(?)
                )
                """;

        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, username);

            try (ResultSet rs = ps.executeQuery()) {

                return rs.next() && rs.getBoolean(1);
            }

        } catch (SQLException e) {

            throw new DatabaseException(
                    "Failed to check username.", e);
        }
    }

    public int countActiveAdmins(int branchId) {

        String sql = """
                SELECT COUNT(*)
                FROM users
                WHERE branch_id = ?
                  AND role = 'ADMIN'
                  AND is_active = TRUE
                """;

        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, branchId);

            try (ResultSet rs = ps.executeQuery()) {

                return rs.next() ? rs.getInt(1) : 0;
            }

        } catch (SQLException e) {

            throw new DatabaseException(
                    "Failed to count active administrators.", e);
        }
    }

    private StaffSummary mapRow(ResultSet rs)
            throws SQLException {

        return new StaffSummary(
                rs.getInt("user_id"),
                rs.getInt("branch_id"),
                rs.getString("username"),
                rs.getString("full_name"),
                Role.valueOf(rs.getString("role")),
                rs.getBoolean("is_active"),
                rs.getBoolean("must_change_password"),
                rs.getObject(
                        "created_at", OffsetDateTime.class),
                rs.getObject(
                        "last_login_at", OffsetDateTime.class));
    }

    public int createStaff(
            int branchId,
            String username,
            String fullName,
            Role role,
            String passwordHash) {

        String sql = """
                INSERT INTO users (
                    branch_id,
                    username,
                    full_name,
                    role,
                    password_hash,
                    is_active,
                    must_change_password,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, ?, ?, ?, TRUE, TRUE,
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                RETURNING user_id
                """;

        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, branchId);
            ps.setString(2, username);
            ps.setString(3, fullName);
            ps.setString(4, role.name());
            ps.setString(5, passwordHash);

            try (ResultSet rs = ps.executeQuery()) {

                if (rs.next()) {
                    return rs.getInt("user_id");
                }

                throw new SQLException(
                        "Employee ID was not returned.");
            }

        } catch (SQLException e) {

            throw new DatabaseException(
                    "Failed to register employee.", e);
        }
    }

    public boolean updateFullName(
            int branchId,
            int userId,
            String fullName) {

        String sql = """
                UPDATE users
                SET full_name = ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE branch_id = ?
                  AND user_id = ?
                """;

        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, fullName);
            ps.setInt(2, branchId);
            ps.setInt(3, userId);

            return ps.executeUpdate() == 1;

        } catch (SQLException e) {

            throw new DatabaseException(
                    "Failed to update employee details.", e);
        }
    }

    public boolean resetPassword(
            int branchId,
            int userId,
            String temporaryPasswordHash) {

        String sql = """
                UPDATE users
                SET password_hash = ?,
                    must_change_password = TRUE,
                    session_version = session_version + 1,
                    password_changed_at = CURRENT_TIMESTAMP,
                    updated_at = CURRENT_TIMESTAMP
                WHERE branch_id = ?
                  AND user_id = ?
                  AND is_active = TRUE
                """;

        try (Connection conn = DatabaseConfig.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, temporaryPasswordHash);
            ps.setInt(2, branchId);
            ps.setInt(3, userId);

            return ps.executeUpdate() == 1;

        } catch (SQLException e) {

            throw new DatabaseException(
                    "Failed to reset employee password.", e);
        }
    }

    public boolean updateAccountStatus(
            int branchId,
            int actingAdminId,
            int targetUserId,
            boolean active) {

        if (!active && actingAdminId == targetUserId) {

            throw new ValidationException(
                    "You cannot deactivate your own account.");
        }

        return updateAccess(
                branchId,
                actingAdminId,
                targetUserId,
                active,
                null);
    }

    public boolean updateRole(
            int branchId,
            int actingAdminId,
            int targetUserId,
            Role newRole) {

        if (newRole == null) {

            throw new ValidationException(
                    "Employee role is required.");
        }

        if (actingAdminId == targetUserId) {

            throw new ValidationException(
                    "You cannot change your own role.");
        }

        return updateAccess(
                branchId,
                actingAdminId,
                targetUserId,
                null,
                newRole);
    }

    private boolean updateAccess(
            int branchId,
            int actingAdminId,
            int targetUserId,
            Boolean newActive,
            Role newRole) {

        try (Connection conn = DatabaseConfig.getConnection()) {

            conn.setAutoCommit(false);

            try {

                // Serialize staff access changes
                try (Statement statement = conn.createStatement()) {

                    statement.execute(
                            "LOCK TABLE users "
                                    + "IN SHARE ROW EXCLUSIVE MODE");
                }

                // Verify acting administrator
                String adminSql = """
                        SELECT user_id FROM users
                        WHERE user_id = ?
                          AND branch_id = ?
                          AND role = 'ADMIN'
                          AND is_active = TRUE
                          AND must_change_password = FALSE
                        """;

                try (PreparedStatement ps = conn.prepareStatement(adminSql)) {

                    ps.setInt(1, actingAdminId);
                    ps.setInt(2, branchId);

                    try (ResultSet rs = ps.executeQuery()) {

                        if (!rs.next()) {

                            throw new ValidationException(
                                    "Administrator access required.");
                        }
                    }
                }

                // Retrieve target employee
                Role existingRole;
                boolean existingActive;

                String targetSql = """
                        SELECT role, is_active
                        FROM users
                        WHERE user_id = ?
                          AND branch_id = ?
                        FOR UPDATE
                        """;

                try (PreparedStatement ps = conn.prepareStatement(targetSql)) {

                    ps.setInt(1, targetUserId);
                    ps.setInt(2, branchId);

                    try (ResultSet rs = ps.executeQuery()) {

                        if (!rs.next()) {

                            throw new ValidationException(
                                    "Employee not found.");
                        }

                        existingRole = Role.valueOf(
                                rs.getString("role"));

                        existingActive = rs.getBoolean("is_active");
                    }
                }

                Role finalRole = newRole == null
                        ? existingRole
                        : newRole;

                boolean finalActive = newActive == null
                        ? existingActive
                        : newActive;

                // Protect doctor profile relationships
                if (existingRole != finalRole
                        && (existingRole == Role.DOCTOR
                                || finalRole == Role.DOCTOR)) {

                    throw new ValidationException(
                            "Doctor role changes require "
                                    + "doctor profile management.");
                }

                // Protect the last active administrator
                boolean removesAdmin = existingRole == Role.ADMIN
                        && existingActive
                        && (finalRole != Role.ADMIN
                                || !finalActive);

                if (removesAdmin) {

                    String countSql = """
                            SELECT COUNT(*) FROM users
                            WHERE branch_id = ?
                              AND role = 'ADMIN'
                              AND is_active = TRUE
                            """;

                    try (PreparedStatement ps = conn.prepareStatement(countSql)) {

                        ps.setInt(1, branchId);

                        try (ResultSet rs = ps.executeQuery()) {

                            rs.next();

                            if (rs.getInt(1) <= 1) {

                                throw new ValidationException(
                                        "Cannot remove the last "
                                                + "active administrator.");
                            }
                        }
                    }
                }

                // Update only the requested access property
                String updateSql;

                if (newRole != null) {

                    updateSql = """
                            UPDATE users
                            SET role = ?,
                                session_version = session_version + 1,
                                updated_at = CURRENT_TIMESTAMP
                            WHERE user_id = ?
                              AND branch_id = ?
                            """;

                } else {

                    updateSql = """
                            UPDATE users
                            SET is_active = ?,
                                session_version = session_version + 1,
                                updated_at = CURRENT_TIMESTAMP
                            WHERE user_id = ?
                              AND branch_id = ?
                            """;
                }

                int affected;

                try (PreparedStatement ps = conn.prepareStatement(updateSql)) {

                    if (newRole != null) {
                        ps.setString(1, finalRole.name());
                    } else {
                        ps.setBoolean(1, finalActive);
                    }

                    ps.setInt(2, targetUserId);
                    ps.setInt(3, branchId);

                    affected = ps.executeUpdate();
                }

                conn.commit();

                return affected == 1;

            } catch (SQLException | RuntimeException e) {

                try {
                    conn.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }

                throw e;
            }

        } catch (SQLException e) {

            throw new DatabaseException(
                    "Failed to update employee access.", e);
        }
    }
}
