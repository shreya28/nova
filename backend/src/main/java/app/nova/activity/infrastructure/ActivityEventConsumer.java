package app.nova.activity.infrastructure;

import app.nova.activity.application.ActivityService;
import app.nova.shared.events.EventEnvelope;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Projects domain events into the activity history. Safe to replay: inserts are keyed by event id. */
@Component
public class ActivityEventConsumer {

    private final ActivityService activity;
    private final JsonMapper json;

    public ActivityEventConsumer(ActivityService activity, JsonMapper json) {
        this.activity = activity;
        this.json = json.rebuild().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    }

    @KafkaListener(id = "nova-activity", groupId = "nova-activity", topics = "${nova.events.topic:nova.events.v1}")
    public void onEvent(String message) {
        activity.record(json.readValue(message, EventEnvelope.class));
    }
}
