package app.nova.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import app.nova.shared.events.EventEnvelope;
import app.nova.shared.events.EventsProperties;
import app.nova.shared.events.infrastructure.EventSender;
import app.nova.shared.events.infrastructure.OutboxEvent;
import app.nova.shared.events.infrastructure.OutboxRelay;
import app.nova.shared.events.infrastructure.OutboxRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

class OutboxRelayTest {

    private final Instant t0 = Instant.parse("2026-12-20T10:00:00Z");
    private final MutableClock clock = new MutableClock(t0);
    private final OutboxRepository repo = mock(OutboxRepository.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private final List<EventEnvelope> delivered = new ArrayList<>();
    private boolean brokerUp = true;
    private final EventSender sender = e -> {
        if (!brokerUp) throw new IllegalStateException("broker down");
        delivered.add(e);
    };

    @SuppressWarnings("unchecked")
    private OutboxRelay relay(List<OutboxEvent> pending) {
        when(tx.execute(any())).thenAnswer(inv -> ((TransactionCallback<Object>) inv.getArgument(0)).doInTransaction(null));
        when(repo.lockNextBatch(anyInt())).thenAnswer(inv -> pending.stream().filter(e -> e.getPublishedAt() == null).toList());
        return new OutboxRelay(repo, sender, tx, JsonMapper.builder().build(), new EventsProperties("t", 1, 100, Duration.ofDays(7)), clock);
    }

    private OutboxEvent event(String type) {
        return new OutboxEvent(UUID.randomUUID(), UUID.randomUUID(), "task", UUID.randomUUID(), type, "{\"n\":1}", t0);
    }

    @Test
    void failureKeepsEventsStopsTheBatchAndBacksOff() {
        var a = event("task.created");
        var b = event("task.completed");
        var relay = relay(List.of(a, b));
        brokerUp = false;

        relay.relayPending();
        assertThat(a.getPublishedAt()).isNull();
        assertThat(a.getAttempts()).isEqualTo(1);
        assertThat(a.getLastError()).contains("broker down");
        assertThat(b.getAttempts()).as("batch stops at first failure to keep order").isZero();

        // Paused: no attempt until the backoff elapses, even once the broker is back.
        brokerUp = true;
        relay.relayPending();
        assertThat(delivered).isEmpty();

        clock.advance(Duration.ofSeconds(3));
        relay.relayPending();
        assertThat(delivered).extracting(EventEnvelope::type).containsExactly("task.created", "task.completed");
        assertThat(a.getPublishedAt()).isNotNull();
        assertThat(delivered.get(0).data()).containsEntry("n", 1);
    }

    static final class MutableClock extends Clock {
        private Instant now;
        MutableClock(Instant now) { this.now = now; }
        void advance(Duration d) { now = now.plus(d); }
        @Override public Instant instant() { return now; }
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
    }
}
