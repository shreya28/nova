package app.nova.intelligence.infrastructure;

import app.nova.intelligence.application.DocumentIndexer;
import app.nova.shared.events.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Indexes newly uploaded documents for the assistant. Failures are recorded and retried by the indexer, not by Kafka. */
@Component
public class DocumentIndexConsumer {

    private static final Logger log = LoggerFactory.getLogger(DocumentIndexConsumer.class);

    private final DocumentIndexer indexer;
    private final JsonMapper json;

    public DocumentIndexConsumer(DocumentIndexer indexer, JsonMapper json) {
        this.indexer = indexer;
        this.json = json.rebuild().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    }

    @KafkaListener(id = "nova-intelligence", groupId = "nova-intelligence", topics = "${nova.events.topic:nova.events.v1}")
    public void onEvent(String message) {
        EventEnvelope e = json.readValue(message, EventEnvelope.class);
        if (!"document.uploaded".equals(e.type()) || e.aggregateId() == null) return;
        try {
            indexer.onUploaded(e.userId(), e.aggregateId());
        } catch (RuntimeException ex) {
            log.warn("Indexing on upload failed for document {}: {}", e.aggregateId(), ex.getClass().getSimpleName());
        }
    }
}
