package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.model.AuditLog;
import com.hms.model.AuditOutcome;

import java.sql.*;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

public class AuditRepository {

    // Insert a new audit event using a dedicated connection
    public void insert(
            Integer branchId,
            Integer actorUserId,
            String actorUsername,
            String action,
            String targetType,
            String targetId,
            AuditOutcome outcome,
            String details) {

        try (Connection conn = DatabaseConfig.getConnection()) {
            insert(conn, branchId, actorUserId, actorUsername, action, targetType, targetId, outcome, details);
        } catch (SQLException e) {
            throw new DatabaseException(
                    "Failed to record security audit event.", e);
        }
    }

    // Insert a new audit event within an existing transaction
    public void insert(
            Connection conn,
            Integer branchId,
            Integer actorUserId,
            String actorUsername,
            String action,
            String targetType,
            String targetId,
            AuditOutcome outcome,
            String details) throws SQLException {

        String sql = """
                INSERT INTO security_audit_logs (
                    branch_id,
                    actor_user_id,
                    actor_username,
                    action,
                    target_type,
                    target_id,
                    outcome,
                    details
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """;

        try (PreparedStatement ps = conn.prepareStatement(sql)) {

            if (branchId == null) {
                ps.setNull(1, Types.INTEGER);
            } else {
                ps.setInt(1, branchId);
            }

            if (actorUserId == null) {
                ps.setNull(2, Types.INTEGER);
            } else {
                ps.setInt(2, actorUserId);
            }

            ps.setString(3, actorUsername);
            ps.setString(4, action);
            ps.setString(5, targetType);
            ps.setString(6, targetId);
            ps.setString(7, outcome.name());
            ps.setString(8, details);

            if (ps.executeUpdate() != 1) {
                throw new SQLException(
                        "Audit record was not inserted."
                );
            }
        }
    }

    // Retrieve latest audit records for a branch
    public List<AuditLog> findRecent(
            int branchId,
            int limit) {

        int safeLimit = Math.max(
                1, Math.min(limit, 500)
        );

        String sql = """
                SELECT audit_id,
                       branch_id,
                       actor_user_id,
                       actor_username,
                       action,
                       target_type,
                       target_id,
                       outcome,
                       details,
                       created_at
                FROM security_audit_logs
                WHERE branch_id = ?
                ORDER BY created_at DESC, audit_id DESC
                LIMIT ?
                """;

        List<AuditLog> logs = new ArrayList<>();

        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, branchId);
            ps.setInt(2, safeLimit);

            try (ResultSet rs = ps.executeQuery()) {

                while (rs.next()) {
                    logs.add(mapRow(rs));
                }
            }

            return logs;

        } catch (SQLException e) {

            throw new DatabaseException(
                    "Failed to retrieve security audit logs.", e);
        }
    }

    private AuditLog mapRow(ResultSet rs)
            throws SQLException {

        return new AuditLog(
                rs.getLong("audit_id"),
                rs.getObject("branch_id", Integer.class),
                rs.getObject("actor_user_id", Integer.class),
                rs.getString("actor_username"),
                rs.getString("action"),
                rs.getString("target_type"),
                rs.getString("target_id"),
                AuditOutcome.valueOf(
                        rs.getString("outcome")
                ),
                rs.getString("details"),
                rs.getObject(
                        "created_at", OffsetDateTime.class)
        );
    }
}
