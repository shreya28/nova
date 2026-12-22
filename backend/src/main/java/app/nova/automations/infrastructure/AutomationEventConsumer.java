package app.nova.automations.infrastructure;

import app.nova.automations.application.AutomationEngine;
import app.nova.shared.events.EventEnvelope;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Feeds events to the automation engine. Redelivered events do nothing: executions are keyed by event id. */
@Component
public class AutomationEventConsumer {

    private final AutomationEngine engine;
    private final JsonMapper json;

    public AutomationEventConsumer(AutomationEngine engine, JsonMapper json) {
        this.engine = engine;
        this.json = json.rebuild().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    }

    @KafkaListener(id = "nova-automations", groupId = "nova-automations", topics = "${nova.events.topic:nova.events.v1}")
    public void onEvent(String message) {
        engine.onEvent(json.readValue(message, EventEnvelope.class));
    }
}
