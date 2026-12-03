package com.hms.security;

import com.hms.exception.ValidationException;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class LoginAttemptServiceTest {

    private static class MutableClock extends Clock {

        private Instant now =
                Instant.parse("2026-12-03T08:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(now, zone);
        }

        @Override
        public Instant instant() {
            return now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }
    }

    private final MutableClock clock = new MutableClock();

    private final LoginAttemptService service =
            new LoginAttemptService(clock);

    @Test
    void newUserHasFiveAttempts() {

        assertEquals(5,
                service.getRemainingAttempts("admin"));

        assertFalse(service.isLocked("admin"));
    }

    @Test
    void failedLoginReducesAttempts() {

        service.recordFailure("admin");

        assertEquals(4,
                service.getRemainingAttempts("admin"));
    }

    @Test
    void fiveFailuresLockLogin() {

        for (int i = 0; i < 5; i++) {
            service.recordFailure("admin");
        }

        assertTrue(service.isLocked("admin"));
    }

    @Test
    void lockedLoginIsRejected() {

        for (int i = 0; i < 5; i++) {
            service.recordFailure("admin");
        }

        assertThrows(
                ValidationException.class,
                () -> service.checkAllowed("admin")
        );
    }

    @Test
    void successfulLoginResetsAttempts() {

        service.recordFailure("admin");
        service.recordFailure("admin");

        service.recordSuccess("admin");

        assertEquals(5,
                service.getRemainingAttempts("admin"));
    }

    @Test
    void differentUsersAreIndependent() {

        for (int i = 0; i < 5; i++) {
            service.recordFailure("admin");
        }

        assertTrue(service.isLocked("admin"));
        assertFalse(service.isLocked("billing"));
    }

    @Test
    void usernameNormalizationWorks() {

        service.recordFailure(" ADMIN ");

        assertEquals(4,
                service.getRemainingAttempts("admin"));
    }

    @Test
    void lockExpiresAfterFifteenMinutes() {

        for (int i = 0; i < 5; i++) {
            service.recordFailure("admin");
        }

        clock.advance(Duration.ofMinutes(15));

        assertFalse(service.isLocked("admin"));

        assertEquals(5,
                service.getRemainingAttempts("admin"));
    }

    @Test
    void repeatedFailureDoesNotExtendLock() {

        for (int i = 0; i < 5; i++) {
            service.recordFailure("admin");
        }

        clock.advance(Duration.ofMinutes(10));

        service.recordFailure("admin");

        clock.advance(Duration.ofMinutes(5));

        assertFalse(service.isLocked("admin"));
    }

    @Test
    void oldFailuresExpire() {

        service.recordFailure("admin");

        clock.advance(Duration.ofMinutes(15));

        assertEquals(5,
                service.getRemainingAttempts("admin"));
    }
}
