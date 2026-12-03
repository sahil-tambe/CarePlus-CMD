package com.hms.model;

import java.time.OffsetDateTime;

public record StaffSummary(
        int userId,
        int branchId,
        String username,
        String fullName,
        Role role,
        boolean active,
        boolean mustChangePassword,
        OffsetDateTime createdAt,
        OffsetDateTime lastLoginAt
) {
}
