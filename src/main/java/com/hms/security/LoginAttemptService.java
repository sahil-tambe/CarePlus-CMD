package com.hms.security;

import com.hms.exception.ValidationException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public class LoginAttemptService {

    public static final int MAX_ATTEMPTS = 5;

    public static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final LoginAttemptStore store;

    private final Clock clock;

    public LoginAttemptService() {
        this(new InMemoryStore(), Clock.systemUTC());
    }

    public LoginAttemptService(Clock clock) {
        this(new InMemoryStore(), clock);
    }

    public LoginAttemptService(LoginAttemptStore store) {
        this(store, Clock.systemUTC());
    }

    public LoginAttemptService(LoginAttemptStore store, Clock clock) {
        this.store = Objects.requireNonNull(store);
        this.clock = Objects.requireNonNull(clock);
    }

    private String normalize(String username) {

        if (username == null) {
            return "";
        }

        return username.trim()
                .toLowerCase(Locale.ROOT);
    }

    public synchronized void checkAllowed(String username) {

        Instant now = clock.instant();
        LoginAttemptStore.AttemptState state =
                store.getState(normalize(username), now, LOCK_DURATION);

        if (state != null && state.isLocked(now)) {

            throw new ValidationException(
                    "Too many failed login attempts. "
                            + "Please try again later.");
        }
    }

    public synchronized void recordFailure(String username) {

        String key = normalize(username);

        if (key.isBlank()) {
            return;
        }

        store.recordFailure(key, clock.instant(), MAX_ATTEMPTS, LOCK_DURATION);
    }

    public synchronized void recordSuccess(String username) {

        store.clear(normalize(username));
    }

    public synchronized boolean isLocked(String username) {

        Instant now = clock.instant();
        LoginAttemptStore.AttemptState state =
                store.getState(normalize(username), now, LOCK_DURATION);

        return state != null && state.isLocked(now);
    }

    public synchronized int getRemainingAttempts(String username) {

        Instant now = clock.instant();
        LoginAttemptStore.AttemptState state =
                store.getState(normalize(username), now, LOCK_DURATION);

        if (state == null || state.isExpired(now, LOCK_DURATION)) {
            return MAX_ATTEMPTS;
        }

        return Math.max(0, MAX_ATTEMPTS - state.failedAttempts());
    }

    private static final class InMemoryStore implements LoginAttemptStore {

        private final Map<String, AttemptState> attempts = new HashMap<>();

        private void removeExpired(Instant now, Duration lockDuration) {
            attempts.entrySet().removeIf(entry -> entry.getValue().isExpired(now, lockDuration));
        }

        @Override
        public AttemptState getState(String normalizedUsername, Instant now, Duration lockDuration) {
            removeExpired(now, lockDuration);
            return attempts.get(normalizedUsername);
        }

        @Override
        public void recordFailure(String normalizedUsername, Instant now, int maxAttempts, Duration lockDuration) {
            removeExpired(now, lockDuration);

            AttemptState current = attempts.get(normalizedUsername);
            if (current != null && current.isLocked(now)) {
                return;
            }

            int nextAttempts = (current == null || current.isExpired(now, lockDuration))
                    ? 1
                    : current.failedAttempts() + 1;
            Instant nextLockedUntil = nextAttempts >= maxAttempts
                    ? now.plus(lockDuration)
                    : null;

            attempts.put(normalizedUsername, new AttemptState(nextAttempts, now, nextLockedUntil));
        }

        @Override
        public void clear(String normalizedUsername) {
            attempts.remove(normalizedUsername);
        }
    }
}
