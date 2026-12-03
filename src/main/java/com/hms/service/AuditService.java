package com.hms.service;

import com.hms.model.AuditAction;
import com.hms.model.AuditLog;
import com.hms.model.AuditOutcome;
import com.hms.model.Role;
import com.hms.model.User;
import com.hms.repository.AuditRepository;
import com.hms.security.Permission;

import java.util.List;
import java.util.Objects;

public class AuditService {

    private final AuditRepository auditRepository;

    public AuditService(AuditRepository auditRepository) {

        this.auditRepository =
                Objects.requireNonNull(auditRepository);
    }

    // Record authenticated employee activity
    public void record(
            User actor,
            AuditAction action,
            String targetType,
            String targetId,
            AuditOutcome outcome) {

        record(actor, action, targetType, targetId, outcome, null);
    }

    // Record authenticated employee activity with sanitized details
    public void record(
            User actor,
            AuditAction action,
            String targetType,
            String targetId,
            AuditOutcome outcome,
            String details) {

        Objects.requireNonNull(actor);
        Objects.requireNonNull(action);
        Objects.requireNonNull(outcome);

        auditRepository.insert(
                actor.getBranchId(),
                actor.getUserId(),
                sanitize(actor.getUsername(), 100),
                action.name(),
                sanitize(targetType, 50),
                sanitize(targetId, 100),
                outcome,
                sanitize(details, 500)
        );
    }

    // Record login events without requiring an active session
    public void recordLogin(
            Integer branchId,
            Integer userId,
            String username,
            AuditAction action,
            AuditOutcome outcome) {

        Objects.requireNonNull(action);
        Objects.requireNonNull(outcome);

        if (action != AuditAction.LOGIN
                && action != AuditAction.LOGIN_LOCKED) {

            throw new IllegalArgumentException(
                    "Invalid login audit action."
            );
        }

        auditRepository.insert(
                branchId,
                userId,
                sanitize(username, 100),
                action.name(),
                "USER",
                userId == null
                        ? null : String.valueOf(userId),
                outcome,
                null
        );
    }

    // Only administrators can retrieve branch audit logs
    public List<AuditLog> getRecentLogs(
            AuthService authService,
            int limit) {

        Objects.requireNonNull(authService);

        authService.requireRole(Role.ADMIN);

        authService.requirePermission(
                Permission.VIEW_AUDIT_LOGS
        );

        User admin = authService.getCurrentUser();

        return auditRepository.findRecent(
                admin.getBranchId(),
                limit
        );
    }

    // Prevent control characters and oversized audit values
    private String sanitize(String value, int maxLength) {

        if (value == null) {
            return null;
        }

        String cleaned = value
                .replaceAll("\\p{C}", "")
                .trim();

        if (cleaned.isEmpty()) {
            return null;
        }

        int length = cleaned.codePointCount(
                0, cleaned.length()
        );

        if (length > maxLength) {

            int end = cleaned.offsetByCodePoints(
                    0, maxLength
            );

            return cleaned.substring(0, end);
        }

        return cleaned;
    }
}
