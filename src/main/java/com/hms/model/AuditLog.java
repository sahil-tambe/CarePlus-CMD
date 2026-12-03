package com.hms.model;

import java.time.OffsetDateTime;

public record AuditLog(
        long auditId,
        Integer branchId,
        Integer actorUserId,
        String actorUsername,
        String action,
        String targetType,
        String targetId,
        AuditOutcome outcome,
        String details,
        OffsetDateTime createdAt
) {
}
