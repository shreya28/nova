package app.nova.shared.observability;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.ObservationFilter;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Keeps personal data out of traces and metrics. HTTP observations record the route template (for example
 * {@code /api/v1/tasks/{id}}) but by default also the full URL, query string included, which could carry search text.
 */
@Configuration
public class ObservabilityConfig {

    static final Set<String> DROPPED = Set.of("http.url", "url.full", "url.query", "user_agent.original");

    @Bean
    ObservationFilter dropPersonalKeys() {
        return context -> {
            for (KeyValue kv : context.getHighCardinalityKeyValues()) {
                if (DROPPED.contains(kv.getKey())) context.addHighCardinalityKeyValue(KeyValue.of(kv.getKey(), "redacted"));
            }
            return context;
        };
    }
}
