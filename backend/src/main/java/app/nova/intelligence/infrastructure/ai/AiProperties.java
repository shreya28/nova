package app.nova.intelligence.infrastructure.ai;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings under {@code nova.ai}. API keys come from the environment / git-ignored .env, never from source. */
@ConfigurationProperties("nova.ai")
public record AiProperties(Local local, List<String> cloudOrder, Map<String, Provider> providers, Duration cloudTimeout) {

    public record Local(String baseUrl, String chatModel, String embeddingModel, Duration timeout) {}

    public record Provider(String baseUrl, String apiKey, String model, int dailyLimit) {
        public boolean configured() {
            return apiKey != null && !apiKey.isBlank() && model != null && !model.isBlank();
        }

        /** Never print the key. */
        @Override
        public String toString() {
            return "Provider[" + baseUrl + ", model=" + model + ", key=" + (configured() ? "set" : "missing") + "]";
        }
    }

    public AiProperties {
        cloudOrder = cloudOrder == null ? List.of() : cloudOrder.stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
        providers = providers == null ? Map.of() : providers;
        cloudTimeout = cloudTimeout == null ? Duration.ofSeconds(45) : cloudTimeout;
    }
}
