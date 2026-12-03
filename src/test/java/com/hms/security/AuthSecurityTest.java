package com.hms.security;

import com.hms.exception.DatabaseException;
import com.hms.exception.ValidationException;
import com.hms.model.AuditAction;
import com.hms.model.AuditLog;
import com.hms.model.AuditOutcome;
import com.hms.model.Role;
import com.hms.model.User;
import com.hms.repository.AuditRepository;
import com.hms.repository.UserRepository;
import com.hms.service.AuditService;
import com.hms.service.AuthService;
import org.junit.jupiter.api.Test;
import org.mindrot.jbcrypt.BCrypt;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class AuthSecurityTest {

    private static class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-03T10:00:00Z");

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return Clock.fixed(now, zone);
        }

        @Override
        public Instant instant() {
            return now;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }
    }

    private static class StubUserRepository extends UserRepository {
        User storedUser;
        boolean failUpdate;

        @Override
        public Optional<User> findActiveByUsername(String username) {
            if (storedUser == null || !storedUser.isActive()) {
                return Optional.empty();
            }
            if (!storedUser.getUsername().equalsIgnoreCase(username)) {
                return Optional.empty();
            }
            return Optional.of(copyOf(storedUser));
        }

        @Override
        public boolean recordLastLogin(
                int branchId, int userId, String expectedPasswordHash) {
            return storedUser != null && storedUser.isActive()
                    && storedUser.getPasswordHash().equals(expectedPasswordHash);
        }

        @Override
        public boolean updatePasswordHash(
                int userId, int branchId, String expectedOldHash, String newPasswordHash) {
            if (failUpdate || storedUser == null || !storedUser.isActive()) {
                return false;
            }
            storedUser.setPasswordHash(newPasswordHash);
            storedUser.setMustChangePassword(false);
            storedUser.setSessionVersion(storedUser.getSessionVersion() + 1);
            return true;
        }

        private User copyOf(User src) {
            User u = new User();
            u.setUserId(src.getUserId());
            u.setBranchId(src.getBranchId());
            u.setUsername(src.getUsername());
            u.setPasswordHash(src.getPasswordHash());
            u.setFullName(src.getFullName());
            u.setRole(src.getRole());
            u.setActive(src.isActive());
            u.setMustChangePassword(src.isMustChangePassword());
            u.setSessionVersion(src.getSessionVersion());
            return u;
        }
    }

    private static class RecordingAuditRepository extends AuditRepository {
        final List<AuditLog> events = new ArrayList<>();
        boolean throwOnInsert = false;

        @Override
        public void insert(
                Integer branchId,
                Integer actorUserId,
                String actorUsername,
                String action,
                String targetType,
                String targetId,
                AuditOutcome outcome,
                String details) {
            if (throwOnInsert) {
                throw new DatabaseException("Simulated audit DB failure", new RuntimeException("db down"));
            }
            events.add(new AuditLog(
                    events.size() + 1L,
                    branchId,
                    actorUserId,
                    actorUsername,
                    action,
                    targetType,
                    targetId,
                    outcome,
                    details,
                    OffsetDateTime.now(ZoneOffset.UTC)
            ));
        }
    }

    private User activeReceptionUser() {
        User u = new User();
        u.setUserId(2);
        u.setBranchId(1);
        u.setUsername("reception");
        u.setPasswordHash(BCrypt.hashpw("Reception!2026", BCrypt.gensalt(4)));
        u.setFullName("Priya FrontDesk");
        u.setRole(Role.RECEPTION);
        u.setActive(true);
        u.setMustChangePassword(false);
        u.setSessionVersion(1);
        return u;
    }

    @Test
    void fiveFailedLoginsTriggerLockoutAndAuditEvents() {
        MutableClock clock = new MutableClock();
        StubUserRepository userRepo = new StubUserRepository();
        userRepo.storedUser = activeReceptionUser();
        RecordingAuditRepository auditRepo = new RecordingAuditRepository();
        LoginAttemptService attemptService = new LoginAttemptService(clock);
        AuthService authService = new AuthService(userRepo, attemptService, new AuditService(auditRepo));

        for (int i = 0; i < 5; i++) {
            assertThrows(ValidationException.class,
                    () -> authService.login("reception", "wrong-pass"));
        }

        // Even with the right password, login is blocked while locked
        ValidationException lockedEx = assertThrows(ValidationException.class,
                () -> authService.login("RECEPTION", "Reception!2026"));
        assertTrue(lockedEx.getMessage().contains("Too many failed login attempts"));

        assertTrue(auditRepo.events.stream().anyMatch(e ->
                AuditAction.LOGIN.name().equals(e.action()) && e.outcome() == AuditOutcome.FAILURE));
        assertTrue(auditRepo.events.stream().anyMatch(e ->
                AuditAction.LOGIN_LOCKED.name().equals(e.action()) && e.outcome() == AuditOutcome.DENIED));

        // After 15 minutes, lockout expires automatically
        clock.advance(Duration.ofMinutes(15));
        User loggedIn = authService.login("reception", "Reception!2026");
        assertEquals("reception", loggedIn.getUsername());
        assertEquals(LoginAttemptService.MAX_ATTEMPTS, attemptService.getRemainingAttempts("reception"));
    }

    @Test
    void deniedAccessLogsAttemptedPermissionWithoutSecrets() {
        StubUserRepository userRepo = new StubUserRepository();
        userRepo.storedUser = activeReceptionUser();
        RecordingAuditRepository auditRepo = new RecordingAuditRepository();
        AuthService authService = new AuthService(userRepo, new LoginAttemptService(), new AuditService(auditRepo));

        authService.login("reception", "Reception!2026");

        assertThrows(ValidationException.class,
                () -> authService.requirePermission(Permission.MANAGE_STAFF));

        AuditLog denied = auditRepo.events.stream()
                .filter(e -> AuditAction.ACCESS_DENIED.name().equals(e.action()))
                .findFirst()
                .orElseThrow();
        assertEquals(AuditOutcome.DENIED, denied.outcome());
        assertNotNull(denied.details());
        assertTrue(denied.details().contains("MANAGE_STAFF"));
        assertFalse(denied.details().contains("Reception!2026"));
    }

    @Test
    void temporaryPasswordUserIsBlockedFromProtectedOperations() {
        StubUserRepository userRepo = new StubUserRepository();
        User tempUser = activeReceptionUser();
        tempUser.setMustChangePassword(true);
        userRepo.storedUser = tempUser;
        RecordingAuditRepository auditRepo = new RecordingAuditRepository();
        AuthService authService = new AuthService(userRepo, new LoginAttemptService(), new AuditService(auditRepo));

        authService.login("reception", "Reception!2026");

        assertTrue(authService.hasPermission(Permission.CHANGE_PASSWORD));
        assertFalse(authService.hasPermission(Permission.REGISTER_PATIENT));
        assertThrows(ValidationException.class,
                () -> authService.requirePermission(Permission.REGISTER_PATIENT));
        assertThrows(ValidationException.class,
                () -> authService.requireRole(Role.RECEPTION));

        authService.changePassword("Reception!2026", "NewStrong!2026", "NewStrong!2026");

        assertTrue(auditRepo.events.stream().anyMatch(e ->
                AuditAction.PASSWORD_CHANGED.name().equals(e.action()) && e.outcome() == AuditOutcome.SUCCESS));
        assertThrows(ValidationException.class, authService::getCurrentUser);
    }

    @Test
    void oldSessionCannotBecomeValidAgainAfterDeactivationAndReactivation() {
        StubUserRepository userRepo = new StubUserRepository();
        userRepo.storedUser = activeReceptionUser();
        RecordingAuditRepository auditRepo = new RecordingAuditRepository();
        AuthService authService = new AuthService(userRepo, new LoginAttemptService(), new AuditService(auditRepo));

        authService.login("reception", "Reception!2026");

        // Admin deactivates then reactivates the account before the user's next action
        userRepo.storedUser.setActive(false);
        userRepo.storedUser.setSessionVersion(userRepo.storedUser.getSessionVersion() + 1);
        userRepo.storedUser.setActive(true);
        userRepo.storedUser.setSessionVersion(userRepo.storedUser.getSessionVersion() + 1);

        ValidationException ex = assertThrows(ValidationException.class, authService::getCurrentUser);
        assertTrue(ex.getMessage().contains("account access has changed"));
        assertTrue(auditRepo.events.stream().anyMatch(e ->
                AuditAction.SESSION_REVOKED.name().equals(e.action())));
    }

    @Test
    void normalConcurrentLoginDoesNotInvalidateExistingSession() {
        StubUserRepository userRepo = new StubUserRepository();
        userRepo.storedUser = activeReceptionUser();
        RecordingAuditRepository auditRepo = new RecordingAuditRepository();
        AuthService sessionOne = new AuthService(userRepo, new LoginAttemptService(), new AuditService(auditRepo));
        AuthService sessionTwo = new AuthService(userRepo, new LoginAttemptService(), new AuditService(auditRepo));

        sessionOne.login("reception", "Reception!2026");
        sessionTwo.login("reception", "Reception!2026");

        assertEquals("reception", sessionOne.getCurrentUser().getUsername());
        assertEquals("reception", sessionTwo.getCurrentUser().getUsername());
    }

    @Test
    void auditFailureDoesNotBreakLoginOrLogout() {
        StubUserRepository userRepo = new StubUserRepository();
        userRepo.storedUser = activeReceptionUser();
        RecordingAuditRepository auditRepo = new RecordingAuditRepository();
        auditRepo.throwOnInsert = true;
        AuthService authService = new AuthService(userRepo, new LoginAttemptService(), new AuditService(auditRepo));

        User loggedIn = authService.login("reception", "Reception!2026");
        assertEquals("reception", loggedIn.getUsername());
        assertDoesNotThrow(authService::logout);
    }
}
