package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.model.Role;
import com.hms.model.User;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;

public class UserRepository {

    // Find an active employee by username
    public Optional<User> findActiveByUsername(String username) {

        String sql = """
                SELECT user_id, branch_id, username,
                       password_hash, full_name, role,
                       is_active, must_change_password,
                       session_version
                FROM users
                WHERE username = ? AND is_active = TRUE
                """;

        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, username);

            try (ResultSet rs = ps.executeQuery()) {

                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }

                return Optional.empty();
            }

        } catch (SQLException e) {

            throw new DatabaseException(
                    "Failed to look up user: " + username, e);
        }
    }

    // NEW: Safely update employee password hash
    public boolean updatePasswordHash(
            int userId,
            int branchId,
            String expectedOldHash,
            String newPasswordHash) {

        String sql = """
                UPDATE users
                SET password_hash = ?,
                    must_change_password = FALSE,
                    session_version = session_version + 1,
                    password_changed_at = CURRENT_TIMESTAMP,
                    updated_at = CURRENT_TIMESTAMP
                WHERE user_id = ?
                  AND branch_id = ?
                  AND password_hash = ?
                  AND is_active = TRUE
                """;

        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, newPasswordHash);
            ps.setInt(2, userId);
            ps.setInt(3, branchId);
            ps.setString(4, expectedOldHash);

            return ps.executeUpdate() == 1;

        } catch (SQLException e) {

            throw new DatabaseException(
                    "Failed to update employee password.", e);
        }
    }

    private User mapRow(ResultSet rs) throws SQLException {

        User u = new User();

        u.setUserId(rs.getInt("user_id"));
        u.setBranchId(rs.getInt("branch_id"));
        u.setUsername(rs.getString("username"));
        u.setPasswordHash(rs.getString("password_hash"));
        u.setFullName(rs.getString("full_name"));
        u.setRole(Role.valueOf(rs.getString("role")));
        u.setActive(rs.getBoolean("is_active"));
        u.setMustChangePassword(
                rs.getBoolean("must_change_password")
        );
        u.setSessionVersion(
                rs.getInt("session_version")
        );

        return u;
    }

    public boolean recordLastLogin(
            int branchId,
            int userId,
            String expectedPasswordHash) {

        String sql = """
                UPDATE users
                SET last_login_at = CURRENT_TIMESTAMP
                WHERE branch_id = ?
                  AND user_id = ?
                  AND password_hash = ?
                  AND is_active = TRUE
                """;

        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, branchId);
            ps.setInt(2, userId);
            ps.setString(3, expectedPasswordHash);

            return ps.executeUpdate() == 1;

        } catch (SQLException e) {

            throw new DatabaseException(
                    "Failed to record employee login.", e);
        }
    }

    public Optional<OffsetDateTime> recordLastLoginAndReturnUpdatedAt(
            int branchId,
            int userId,
            String expectedPasswordHash) {

        String sql = """
                UPDATE users
                SET last_login_at = CURRENT_TIMESTAMP
                WHERE branch_id = ?
                  AND user_id = ?
                  AND password_hash = ?
                  AND is_active = TRUE
                RETURNING updated_at
                """;

        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, branchId);
            ps.setInt(2, userId);
            ps.setString(3, expectedPasswordHash);

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.ofNullable(
                            rs.getObject("updated_at", OffsetDateTime.class));
                }
                return Optional.empty();
            }

        } catch (SQLException e) {

            throw new DatabaseException(
                    "Failed to record employee login.", e);
        }
    }
}
