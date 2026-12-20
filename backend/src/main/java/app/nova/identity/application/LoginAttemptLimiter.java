package app.nova.identity.application;

import app.nova.shared.security.SecurityProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Limits failed sign-ins per email address (sliding window) to slow password guessing.
 * <p>
 * Backed by Redis so the limit holds across app instances and restarts. Keys contain a SHA-256 of the normalised
 * email, never the address itself. If Redis is unreachable the limiter falls back to an in-memory window rather
 * than blocking every sign-in, and logs a warning.
 */
@Component
public class LoginAttemptLimiter {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptLimiter.class);
    static final String KEY_PREFIX = "nova:login-failures:";

    /** KEYS[1]=window key; ARGV: cutoff millis (entries before it expire), now millis, unique member, ttl millis. Returns failures in window. */
    private static final RedisScript<Long> RECORD = RedisScript.of("""
            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', '(' .. ARGV[1])
            redis.call('ZADD', KEYS[1], ARGV[2], ARGV[3])
            redis.call('PEXPIRE', KEYS[1], ARGV[4])
            return redis.call('ZCARD', KEYS[1])""", Long.class);

    private final ConcurrentHashMap<String, Deque<Instant>> memory = new ConcurrentHashMap<>();
    private final SecurityProperties props;
    private final Clock clock;
    private final StringRedisTemplate redis;
    private volatile Instant lastWarning = Instant.MIN;
    /** Circuit breaker: after a Redis failure, skip Redis for a while so sign-ins don't each wait for a timeout. */
    private volatile Instant redisRetryAt = Instant.MIN;
    static final java.time.Duration REDIS_RETRY_AFTER = java.time.Duration.ofSeconds(30);

    @Autowired
    public LoginAttemptLimiter(SecurityProperties props, Clock clock, StringRedisTemplate redis) {
        this.props = props;
        this.clock = clock;
        this.redis = redis;
    }

    /** In-memory only (unit tests). */
    public LoginAttemptLimiter(SecurityProperties props, Clock clock) {
        this(props, clock, null);
    }

    private boolean redisAvailable() {
        return redis != null && !clock.instant().isBefore(redisRetryAt);
    }

    public boolean isBlocked(String email) {
        if (redisAvailable()) {
            try {
                long cutoff = clock.millis() - props.loginFailureWindow().toMillis();
                Long n = redis.opsForZSet().count(redisKey(email), cutoff, Double.POSITIVE_INFINITY);
                return n != null && n >= props.loginMaxFailures();
            } catch (RuntimeException e) {
                warn(e);
            }
        }
        return memoryBlocked(email);
    }

    public void recordFailure(String email) {
        memoryRecord(email); // always kept, so a Redis outage mid-attack doesn't reset the count
        if (!redisAvailable()) return;
        try {
            long now = clock.millis();
            long window = props.loginFailureWindow().toMillis();
            redis.execute(RECORD, List.of(redisKey(email)),
                    String.valueOf(now - window), String.valueOf(now), now + ":" + UUID.randomUUID(), String.valueOf(window));
        } catch (RuntimeException e) {
            warn(e);
        }
    }

    public void reset(String email) {
        memory.remove(normalise(email));
        if (!redisAvailable()) return;
        try {
            redis.delete(redisKey(email));
        } catch (RuntimeException e) {
            warn(e);
        }
    }

    static String redisKey(String email) {
        return KEY_PREFIX + TokenService.sha256(normalise(email));
    }

    private boolean memoryBlocked(String email) {
        Deque<Instant> q = memory.get(normalise(email));
        if (q == null) return false;
        synchronized (q) {
            prune(q);
            return q.size() >= props.loginMaxFailures();
        }
    }

    private void memoryRecord(String email) {
        Deque<Instant> q = memory.computeIfAbsent(normalise(email), k -> new ArrayDeque<>());
        synchronized (q) {
            prune(q);
            q.addLast(clock.instant());
        }
    }

    private void prune(Deque<Instant> q) {
        Instant cutoff = clock.instant().minus(props.loginFailureWindow());
        while (!q.isEmpty() && q.peekFirst().isBefore(cutoff)) q.pollFirst();
    }

    private void warn(RuntimeException e) {
        Instant now = clock.instant();
        redisRetryAt = now.plus(REDIS_RETRY_AFTER);
        if (now.isAfter(lastWarning.plusSeconds(60))) {
            lastWarning = now;
            log.warn("Redis unavailable for the login limiter ({}); using the in-memory fallback, retrying Redis in {}s",
                    e.getClass().getSimpleName(), REDIS_RETRY_AFTER.toSeconds());
        }
    }

    private static String normalise(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
