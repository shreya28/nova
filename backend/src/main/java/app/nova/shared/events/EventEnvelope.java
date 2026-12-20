package app.nova.shared.events;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Wire format of an event on the {@code nova.events.v1} topic (JSON). Consumers must tolerate unknown fields and types. */
public record EventEnvelope(
        UUID id,
        String type,
        UUID userId,
        String aggregateType,
        UUID aggregateId,
        Instant occurredAt,
        Map<String, Object> data) {

    public static final int SCHEMA_VERSION = 1;
}
