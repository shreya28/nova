package app.nova.pipelines.infrastructure;

import app.nova.pipelines.application.PipelineService;
import app.nova.shared.events.EventEnvelope;
import java.util.Set;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Starts the document → bill pipeline when a document is uploaded or the user marks it as a bill. A redelivered
 * event is ignored (runs are keyed by event id); a run that throws is retried, then parked on the dead-letter topic.
 */
@Component
public class PipelineEventConsumer {

    static final Set<String> TRIGGERS = Set.of("document.uploaded", "document.reclassified");

    private final PipelineService pipeline;
    private final JsonMapper json;

    public PipelineEventConsumer(PipelineService pipeline, JsonMapper json) {
        this.pipeline = pipeline;
        this.json = json.rebuild().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    }

    @KafkaListener(id = "nova-pipelines", groupId = "nova-pipelines", topics = "${nova.events.topic:nova.events.v1}")
    public void onEvent(String message) {
        EventEnvelope e = json.readValue(message, EventEnvelope.class);
        if (e.userId() == null || e.aggregateId() == null || !TRIGGERS.contains(e.type())) return;
        pipeline.run(e.userId(), e.aggregateId(), PipelineService.Trigger.EVENT, e.id());
    }
}
