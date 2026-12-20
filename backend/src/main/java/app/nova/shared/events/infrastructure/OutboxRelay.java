package app.nova.shared.events.infrastructure;

import app.nova.shared.events.EventEnvelope;
import app.nova.shared.events.EventsProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Moves committed outbox rows to Kafka, oldest first. Delivery is at least once: a crash between the broker ack and the
 * database update re-sends the event, so consumers de-duplicate on the event id. When the broker is unavailable the
 * relay backs off (up to a minute) and events simply wait in the outbox; nothing is lost.
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final Duration MAX_BACKOFF = Duration.ofMinutes(1);
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final OutboxRepository outbox;
    private final EventSender sender;
    private final TransactionTemplate tx;
    private final JsonMapper json;
    private final EventsProperties props;
    private final Clock clock;

    private volatile Instant pausedUntil = Instant.MIN;
    private volatile Duration backoff = Duration.ZERO;

    public OutboxRelay(OutboxRepository outbox, EventSender sender, TransactionTemplate tx, JsonMapper json, EventsProperties props, Clock clock) {
        this.outbox = outbox;
        this.sender = sender;
        this.tx = tx;
        this.json = json;
        this.props = props;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${nova.events.relay-interval-ms:1000}", initialDelayString = "${nova.events.relay-initial-delay-ms:2000}")
    public void relayPending() {
        if (clock.instant().isBefore(pausedUntil)) return;
        int sent;
        do {
            sent = relayBatch();
        } while (sent == props.relayBatchSize());
    }

    /** Sends one batch; returns how many were published. Stops at the first failure to keep per-user order. */
    public int relayBatch() {
        Integer published = tx.execute(status -> {
            int ok = 0;
            for (OutboxEvent e : outbox.lockNextBatch(props.relayBatchSize())) {
                try {
                    sender.send(toEnvelope(e));
                    e.markPublished(clock.instant());
                    ok++;
                } catch (Exception ex) {
                    Throwable root = ex.getCause() != null ? ex.getCause() : ex;
                    e.recordFailure(root.getClass().getSimpleName() + ": " + root.getMessage());
                    pause(root);
                    break;
                }
            }
            return ok;
        });
        int n = published == null ? 0 : published;
        if (n > 0 && !backoff.isZero()) {
            log.info("Event relay recovered; broker reachable again");
            backoff = Duration.ZERO;
        }
        return n;
    }

    private void pause(Throwable cause) {
        backoff = backoff.isZero() ? Duration.ofSeconds(2) : backoff.multipliedBy(2).compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : backoff.multipliedBy(2);
        pausedUntil = clock.instant().plus(backoff);
        log.warn("Event relay paused for {}s: broker unavailable ({}). Events are kept in the outbox.", backoff.toSeconds(), cause.getClass().getSimpleName());
    }

    EventEnvelope toEnvelope(OutboxEvent e) {
        return new EventEnvelope(e.getId(), e.getEventType(), e.getUserId(), e.getAggregateType(), e.getAggregateId(),
                e.getOccurredAt(), json.readValue(e.getPayload(), MAP));
    }

    /** Published events are kept for a week for debugging and replay, then removed. */
    @Scheduled(cron = "${nova.events.cleanup-cron:0 17 3 * * *}", zone = "UTC")
    public void purgePublished() {
        Integer removed = tx.execute(s -> outbox.deletePublishedBefore(clock.instant().minus(props.publishedRetention())));
        if (removed != null && removed > 0) log.info("Removed {} published outbox events older than {}", removed, props.publishedRetention());
    }
}
