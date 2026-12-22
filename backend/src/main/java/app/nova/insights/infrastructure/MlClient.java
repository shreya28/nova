package app.nova.insights.infrastructure;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Calls the internal ML service. Any failure becomes {@link Unavailable}, so callers can fall back to rules. */
@Component
public class MlClient {

    private static final Logger log = LoggerFactory.getLogger(MlClient.class);
    private static final HttpClient HTTP = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(2)).build();

    public static class Unavailable extends RuntimeException {
        public Unavailable(String message) { super(message); }
    }

    private final MlProperties props;
    private final JsonMapper json;
    private final AtomicBoolean lastCallFailed = new AtomicBoolean(false);

    public MlClient(MlProperties props, JsonMapper json) {
        this.props = props;
        this.json = json;
        if (props.token() != null && !props.token().isBlank() && !props.enabled()) {
            log.warn("NOVA_ML_TOKEN is set but shorter than 32 characters, so ML is switched off; insights use simple rules");
        }
    }

    public boolean enabled() {
        return props.enabled();
    }

    public JsonNode post(String path, Object body) {
        if (!props.enabled()) throw new Unavailable("ML is switched off (NOVA_ML_TOKEN is not set).");
        HttpRequest req = HttpRequest.newBuilder(URI.create(props.url() + path))
                .timeout(props.timeout())
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + props.token())
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        try {
            HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                // The status only: the ML service never echoes inputs, and we don't log bodies anyway.
                throw failed("ML service answered HTTP " + res.statusCode() + " for " + path);
            }
            JsonNode node;
            try {
                node = json.readTree(res.body());
            } catch (tools.jackson.core.JacksonException e) {
                throw failed("ML service sent an unreadable reply for " + path);
            }
            // Every reply names its model; anything else (empty body, a proxy page) is not a result.
            if (node == null || !node.isObject() || node.path("model").asString("").isEmpty()) {
                throw failed("ML service sent an unexpected reply for " + path);
            }
            if (lastCallFailed.compareAndSet(true, false)) log.info("ML service is reachable again");
            return node;
        } catch (IOException e) {
            throw failed("ML service unreachable at " + props.url());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unavailable("Interrupted");
        }
    }

    private Unavailable failed(String message) {
        // Log once per outage, not on every request.
        if (lastCallFailed.compareAndSet(false, true)) log.warn("{}; using rules until it's back", message);
        return new Unavailable(message);
    }
}
