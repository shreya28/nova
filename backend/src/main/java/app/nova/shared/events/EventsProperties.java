package app.nova.shared.events;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("nova.events")
public record EventsProperties(
        @DefaultValue("nova.events.v1") String topic,
        @DefaultValue("3") int partitions,
        @DefaultValue("100") int relayBatchSize,
        @DefaultValue("7d") Duration publishedRetention) {}
