package app.nova.shared.observability;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import org.junit.jupiter.api.Test;

class ObservabilityConfigTest {

    @Test
    void redactsFullUrlsQueriesAndUserAgentsButKeepsTheRoute() {
        var context = new Observation.Context();
        context.addHighCardinalityKeyValue(KeyValue.of("http.url", "/api/v1/documents/search?q=salary+slip"));
        context.addHighCardinalityKeyValue(KeyValue.of("url.query", "q=salary+slip"));
        context.addHighCardinalityKeyValue(KeyValue.of("user_agent.original", "Mozilla/5.0"));
        context.addLowCardinalityKeyValue(KeyValue.of("uri", "/api/v1/documents/search"));

        var out = new ObservabilityConfig().dropPersonalKeys().map(context);

        assertThat(out.getHighCardinalityKeyValue("http.url").getValue()).isEqualTo("redacted");
        assertThat(out.getHighCardinalityKeyValue("url.query").getValue()).isEqualTo("redacted");
        assertThat(out.getHighCardinalityKeyValue("user_agent.original").getValue()).isEqualTo("redacted");
        assertThat(out.getLowCardinalityKeyValue("uri").getValue()).isEqualTo("/api/v1/documents/search");
    }

    @Test
    void replacesErrorsWithTheirClassNameOnly() {
        var context = new Observation.Context();
        context.setError(new IllegalStateException("Key (email)=(person@example.com) already exists"));

        var out = new ObservabilityConfig().dropPersonalKeys().map(context);

        assertThat(out.getError()).isInstanceOf(ObservabilityConfig.RedactedError.class);
        assertThat(out.getError().getMessage()).isEqualTo("java.lang.IllegalStateException");
        assertThat(out.getError().getStackTrace()).isEmpty();
        assertThat(new ObservabilityConfig().dropPersonalKeys().map(out).getError()).isSameAs(out.getError());
    }
}
