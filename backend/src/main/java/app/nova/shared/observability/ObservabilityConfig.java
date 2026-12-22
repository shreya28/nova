package app.nova.shared.observability;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.ObservationFilter;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Keeps personal data out of traces and metrics.
 * <ul>
 *   <li>HTTP observations record the route template (for example {@code /api/v1/tasks/{id}}) but by default also the
 *       full URL, query string included, which could carry search text: those values are replaced.</li>
 *   <li>An error attached to an observation is exported as a span event with its message and stack trace. Messages can
 *       quote submitted values (validation "rejected value [...]", constraint "Key (email)=(...)"), so the error is
 *       swapped for one that carries only the original class name.</li>
 * </ul>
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
            Throwable error = context.getError();
            if (error != null && !(error instanceof RedactedError)) context.setError(new RedactedError(error.getClass().getName()));
            return context;
        };
    }

    /** Stands in for an exception in telemetry: the original class name only, no message, no stack trace. */
    static final class RedactedError extends RuntimeException {
        RedactedError(String originalClass) {
            super(originalClass, null, false, false);
        }
    }
}
