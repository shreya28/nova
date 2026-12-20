package app.nova.identity.application;

import app.nova.shared.security.SecurityProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Limits failed sign-ins per email address (sliding window) to slow password guessing.
 * In-memory for a single instance; replaced by a Redis-backed limiter in Phase 4.
 */
@Component
public class LoginAttemptLimiter {

    private final ConcurrentHashMap<String, Deque<Instant>> failures = new ConcurrentHashMap<>();
    private final SecurityProperties props;
    private final Clock clock;

    public LoginAttemptLimiter(SecurityProperties props, Clock clock) {
        this.props = props;
        this.clock = clock;
    }

    public boolean isBlocked(String email) {
        Deque<Instant> q = failures.get(key(email));
        if (q == null) return false;
        synchronized (q) {
            prune(q);
            return q.size() >= props.loginMaxFailures();
        }
    }

    public void recordFailure(String email) {
        Deque<Instant> q = failures.computeIfAbsent(key(email), k -> new ArrayDeque<>());
        synchronized (q) {
            prune(q);
            q.addLast(clock.instant());
        }
    }

    public void reset(String email) {
        failures.remove(key(email));
    }

    private void prune(Deque<Instant> q) {
        Instant cutoff = clock.instant().minus(props.loginFailureWindow());
        while (!q.isEmpty() && q.peekFirst().isBefore(cutoff)) q.pollFirst();
    }

    private static String key(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
