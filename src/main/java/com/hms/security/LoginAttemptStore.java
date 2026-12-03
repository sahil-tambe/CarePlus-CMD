package com.hms.security;

import java.time.Duration;
import java.time.Instant;

/**
 * Storage abstraction for tracking failed login attempts and temporary lockouts.
 */
public interface LoginAttemptStore {

    record AttemptState(int failedAttempts, Instant lastFailure, Instant lockedUntil) {
        public boolean isExpired(Instant now, Duration lockDuration) {
            if (lockedUntil != null) {
                return !now.isBefore(lockedUntil);
            }
            return lastFailure != null && !now.isBefore(lastFailure.plus(lockDuration));
        }

        public boolean isLocked(Instant now) {
            return lockedUntil != null && now.isBefore(lockedUntil);
        }
    }

    AttemptState getState(String normalizedUsername, Instant now, Duration lockDuration);

    void recordFailure(String normalizedUsername, Instant now, int maxAttempts, Duration lockDuration);

    void clear(String normalizedUsername);
}
