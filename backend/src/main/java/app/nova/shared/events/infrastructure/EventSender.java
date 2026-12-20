package app.nova.shared.events.infrastructure;

import app.nova.shared.events.EventEnvelope;

/** Delivers one event to the broker, synchronously. Throws if the broker did not acknowledge it. */
public interface EventSender {
    void send(EventEnvelope event) throws Exception;
}
