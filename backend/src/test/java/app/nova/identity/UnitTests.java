package app.nova.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.nova.identity.application.LoginAttemptLimiter;
import app.nova.shared.Ids;
import app.nova.shared.security.SecurityProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UnitTests {

    /** A clock tests can move forward. */
    static final class MutableClock extends Clock {
        Instant now;
        MutableClock(Instant start) { this.now = start; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
        void advance(Duration d) { now = now.plus(d); }
    }

    static SecurityProperties props() {
        return new SecurityProperties("unit-test-secret-0123456789abcdefghijkl", Duration.ofMinutes(15), Duration.ofDays(30),
                true, List.of("http://localhost:5173"), 3, Duration.ofMinutes(15));
    }

    @Test
    void idsAreVersion7VariantRfcAndUnique() {
        var seen = new HashSet<UUID>();
        for (int i = 0; i < 10_000; i++) {
            UUID id = Ids.newId();
            assertThat(id.version()).isEqualTo(7);
            assertThat(id.variant()).isEqualTo(2);
            assertThat(seen.add(id)).isTrue();
        }
    }

    @Test
    void idsAreTimeOrderedAcrossMilliseconds() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-20T10:00:00Z"));
        UUID a = Ids.newId(clock);
        clock.advance(Duration.ofMillis(1));
        UUID b = Ids.newId(clock);
        assertThat(a.toString().compareTo(b.toString())).isNegative();
    }

    @Test
    void limiterBlocksAfterMaxFailuresAndForgetsAfterWindow() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-20T10:00:00Z"));
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(props(), clock);
        for (int i = 0; i < 3; i++) limiter.recordFailure("A@Example.com ");
        assertThat(limiter.isBlocked("a@example.com")).isTrue();
        clock.advance(Duration.ofMinutes(16));
        assertThat(limiter.isBlocked("a@example.com")).isFalse();
    }

    @Test
    void limiterFallsBackToMemoryAndStopsCallingRedisDuringAnOutage() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-20T10:00:00Z"));
        var redis = org.mockito.Mockito.mock(org.springframework.data.redis.core.StringRedisTemplate.class);
        org.mockito.Mockito.when(redis.opsForZSet()).thenThrow(new org.springframework.data.redis.RedisConnectionFailureException("down"));
        org.mockito.Mockito.when(redis.execute(org.mockito.ArgumentMatchers.<org.springframework.data.redis.core.script.RedisScript<Long>>any(),
                org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.<Object[]>any()))
                .thenThrow(new org.springframework.data.redis.RedisConnectionFailureException("down"));
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(props(), clock, redis);

        assertThat(limiter.isBlocked("c@example.com")).isFalse();            // first call hits Redis, fails, opens the breaker
        for (int i = 0; i < 3; i++) limiter.recordFailure("c@example.com");  // counted in memory
        assertThat(limiter.isBlocked("c@example.com")).isTrue();             // limit still enforced during the outage
        org.mockito.Mockito.verify(redis, org.mockito.Mockito.times(1)).opsForZSet();

        clock.advance(Duration.ofSeconds(31));                                // breaker half-opens: Redis is tried again
        limiter.isBlocked("c@example.com");
        org.mockito.Mockito.verify(redis, org.mockito.Mockito.times(2)).opsForZSet();
    }

    @Test
    void limiterResetClearsFailures() {
        LoginAttemptLimiter limiter = new LoginAttemptLimiter(props(), Clock.systemUTC());
        limiter.recordFailure("b@example.com");
        limiter.recordFailure("b@example.com");
        limiter.reset("b@example.com");
        limiter.recordFailure("b@example.com");
        assertThat(limiter.isBlocked("b@example.com")).isFalse();
    }

    @Test
    void shortJwtSecretIsRejectedAtStartup() {
        assertThatThrownBy(() -> new SecurityProperties("too-short", Duration.ofMinutes(15), Duration.ofDays(30), true, List.of(), 5, Duration.ofMinutes(15)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SecurityProperties(null, Duration.ofMinutes(15), Duration.ofDays(30), true, List.of(), 5, Duration.ofMinutes(15)))
                .isInstanceOf(IllegalStateException.class);
    }
}
