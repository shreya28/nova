package app.nova.shared.events.infrastructure;

import app.nova.shared.events.EventEnvelope;
import app.nova.shared.events.EventsProperties;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class KafkaEventSender implements EventSender {

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final EventsProperties props;

    public KafkaEventSender(KafkaTemplate<String, String> kafka, JsonMapper json, EventsProperties props) {
        this.kafka = kafka;
        this.json = json;
        this.props = props;
    }

    @Override
    public void send(EventEnvelope event) throws Exception {
        // Keyed by user: all of one user's events land on one partition, in order.
        String key = event.userId() == null ? event.aggregateId() == null ? null : event.aggregateId().toString() : event.userId().toString();
        ProducerRecord<String, String> record = new ProducerRecord<>(props.topic(), key, json.writeValueAsString(event));
        record.headers().add("nova-event-type", event.type().getBytes(StandardCharsets.UTF_8));
        record.headers().add("nova-schema-version", String.valueOf(EventEnvelope.SCHEMA_VERSION).getBytes(StandardCharsets.UTF_8));
        kafka.send(record).get(15, TimeUnit.SECONDS);
    }
}
