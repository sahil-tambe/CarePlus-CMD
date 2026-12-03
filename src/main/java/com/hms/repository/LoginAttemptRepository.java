package com.hms.repository;

import com.hms.config.DatabaseConfig;
import com.hms.exception.DatabaseException;
import com.hms.security.LoginAttemptStore;

import java.sql.*;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * PostgreSQL-backed LoginAttemptStore for persistent, multi-instance lockout tracking.
 */
public class LoginAttemptRepository implements LoginAttemptStore {

    private static final int MAX_TRACKED_USERNAMES = 10_000;

    @Override
    public AttemptState getState(String normalizedUsername, Instant now, Duration lockDuration) {
        if (normalizedUsername == null || normalizedUsername.isBlank()) {
            return null;
        }
        String key = truncateKey(normalizedUsername);

        String pruneSql = """
                DELETE FROM login_attempts
                WHERE (locked_until IS NOT NULL AND locked_until <= ?)
                   OR (locked_until IS NULL AND last_failure_at IS NOT NULL AND last_failure_at <= ?)
                """;
        String selectSql = """
                SELECT failed_attempts, last_failure_at, locked_until
                FROM login_attempts
                WHERE username_key = ?
                """;

        try (Connection conn = DatabaseConfig.getConnection()) {
            try (PreparedStatement prunePs = conn.prepareStatement(pruneSql)) {
                OffsetDateTime nowOdt = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
                OffsetDateTime expiryCutoff = OffsetDateTime.ofInstant(now.minus(lockDuration), ZoneOffset.UTC);
                prunePs.setObject(1, nowOdt);
                prunePs.setObject(2, expiryCutoff);
                prunePs.executeUpdate();
            }

            try (PreparedStatement selectPs = conn.prepareStatement(selectSql)) {
                selectPs.setString(1, key);
                try (ResultSet rs = selectPs.executeQuery()) {
                    if (!rs.next()) {
                        return null;
                    }
                    return mapRow(rs);
                }
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to check login attempt state.", e);
        }
    }

    @Override
    public void recordFailure(String normalizedUsername, Instant now, int maxAttempts, Duration lockDuration) {
        if (normalizedUsername == null || normalizedUsername.isBlank()) {
            return;
        }
        String key = truncateKey(normalizedUsername);
        OffsetDateTime nowOdt = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        OffsetDateTime expiryCutoff = OffsetDateTime.ofInstant(now.minus(lockDuration), ZoneOffset.UTC);

        try (Connection conn = DatabaseConfig.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Prune expired entries to prevent unbounded table growth from unknown usernames
                String pruneSql = """
                        DELETE FROM login_attempts
                        WHERE (locked_until IS NOT NULL AND locked_until <= ?)
                           OR (locked_until IS NULL AND last_failure_at IS NOT NULL AND last_failure_at <= ?)
                        """;
                try (PreparedStatement prunePs = conn.prepareStatement(pruneSql)) {
                    prunePs.setObject(1, nowOdt);
                    prunePs.setObject(2, expiryCutoff);
                    prunePs.executeUpdate();
                }

                // Cap table size if flooded with unknown usernames
                String countSql = "SELECT COUNT(*) FROM login_attempts";
                int totalRows;
                try (PreparedStatement countPs = conn.prepareStatement(countSql);
                     ResultSet rs = countPs.executeQuery()) {
                    rs.next();
                    totalRows = rs.getInt(1);
                }

                if (totalRows >= MAX_TRACKED_USERNAMES) {
                    String evictSql = """
                            DELETE FROM login_attempts
                            WHERE username_key IN (
                                SELECT username_key FROM login_attempts
                                WHERE locked_until IS NULL
                                ORDER BY last_failure_at ASC NULLS FIRST
                                LIMIT 1
                            )
                            """;
                    try (PreparedStatement evictPs = conn.prepareStatement(evictSql)) {
                        evictPs.executeUpdate();
                    }
                }

                // Ensure row exists safely under concurrency
                String ensureSql = """
                        INSERT INTO login_attempts (username_key, failed_attempts, last_failure_at, locked_until, updated_at)
                        VALUES (?, 0, NULL, NULL, ?)
                        ON CONFLICT (username_key) DO NOTHING
                        """;
                try (PreparedStatement ensurePs = conn.prepareStatement(ensureSql)) {
                    ensurePs.setString(1, key);
                    ensurePs.setObject(2, nowOdt);
                    ensurePs.executeUpdate();
                }

                // Lock row for atomic update
                String lockRowSql = """
                        SELECT failed_attempts, last_failure_at, locked_until
                        FROM login_attempts
                        WHERE username_key = ?
                        FOR UPDATE
                        """;
                AttemptState current;
                try (PreparedStatement lockPs = conn.prepareStatement(lockRowSql)) {
                    lockPs.setString(1, key);
                    try (ResultSet rs = lockPs.executeQuery()) {
                        if (!rs.next()) {
                            conn.rollback();
                            return;
                        }
                        current = mapRow(rs);
                    }
                }

                if (current.isLocked(now)) {
                    conn.commit();
                    return;
                }

                int nextAttempts = current.isExpired(now, lockDuration)
                        ? 1
                        : current.failedAttempts() + 1;
                OffsetDateTime nextLockedUntil = nextAttempts >= maxAttempts
                        ? OffsetDateTime.ofInstant(now.plus(lockDuration), ZoneOffset.UTC)
                        : null;

                String updateSql = """
                        UPDATE login_attempts
                        SET failed_attempts = ?,
                            last_failure_at = ?,
                            locked_until = ?,
                            updated_at = ?
                        WHERE username_key = ?
                        """;
                try (PreparedStatement updatePs = conn.prepareStatement(updateSql)) {
                    updatePs.setInt(1, nextAttempts);
                    updatePs.setObject(2, nowOdt);
                    if (nextLockedUntil == null) {
                        updatePs.setNull(3, Types.TIMESTAMP_WITH_TIMEZONE);
                    } else {
                        updatePs.setObject(3, nextLockedUntil);
                    }
                    updatePs.setObject(4, nowOdt);
                    updatePs.setString(5, key);
                    updatePs.executeUpdate();
                }

                conn.commit();
            } catch (SQLException | RuntimeException e) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackErr) {
                    e.addSuppressed(rollbackErr);
                }
                throw e;
            }
        } catch (SQLException e) {
            throw new DatabaseException("Failed to record failed login attempt.", e);
        }
    }

    @Override
    public void clear(String normalizedUsername) {
        if (normalizedUsername == null || normalizedUsername.isBlank()) {
            return;
        }
        String key = truncateKey(normalizedUsername);
        String sql = "DELETE FROM login_attempts WHERE username_key = ?";
        try (Connection conn = DatabaseConfig.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, key);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DatabaseException("Failed to clear login attempt state.", e);
        }
    }

    private AttemptState mapRow(ResultSet rs) throws SQLException {
        int failedAttempts = rs.getInt("failed_attempts");
        OffsetDateTime lastFailureOdt = rs.getObject("last_failure_at", OffsetDateTime.class);
        OffsetDateTime lockedUntilOdt = rs.getObject("locked_until", OffsetDateTime.class);
        return new AttemptState(
                failedAttempts,
                lastFailureOdt == null ? null : lastFailureOdt.toInstant(),
                lockedUntilOdt == null ? null : lockedUntilOdt.toInstant()
        );
    }

    private String truncateKey(String key) {
        return key.length() > 100 ? key.substring(0, 100) : key;
    }
}
