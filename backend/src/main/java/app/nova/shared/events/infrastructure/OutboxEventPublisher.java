package app.nova.shared.events.infrastructure;

import app.nova.shared.Ids;
import app.nova.shared.events.EventPublisher;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Component
public class OutboxEventPublisher implements EventPublisher {

    private final OutboxRepository outbox;
    private final JsonMapper json;
    private final Clock clock;

    public OutboxEventPublisher(OutboxRepository outbox, JsonMapper json, Clock clock) {
        this.outbox = outbox;
        this.json = json;
        this.clock = clock;
    }

    /** MANDATORY: an event without the surrounding business transaction would break the outbox guarantee. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(UUID userId, String aggregateType, UUID aggregateId, String eventType, Map<String, ?> data) {
        outbox.save(new OutboxEvent(Ids.newId(clock), userId, aggregateType, aggregateId, eventType,
                json.writeValueAsString(data == null ? Map.of() : data), clock.instant()));
    }
}
