package app.nova.shared.events;

import java.util.Map;
import java.util.UUID;

/**
 * Records a domain event in the transactional outbox. Must be called inside the transaction that makes the change,
 * so the event is stored if and only if the change commits. Delivery to Kafka happens afterwards, at least once.
 * <p>
 * Keep {@code data} free of personal content: identifiers, enums, counts and dates only.
 */
public interface EventPublisher {

    void publish(UUID userId, String aggregateType, UUID aggregateId, String eventType, Map<String, ?> data);

    default void publish(UUID userId, String aggregateType, UUID aggregateId, String eventType) {
        publish(userId, aggregateType, aggregateId, eventType, Map.of());
    }
}
