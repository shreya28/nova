package app.nova.intelligence.infrastructure.ai;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Groq and OpenRouter (OpenAI-compatible chat completions). Only ever receives GENERAL requests. */
public class OpenAiCompatibleProvider implements ChatProvider {

    private final String id;
    private final String displayName;
    private final AiProperties.Provider cfg;
    private final Duration timeout;
    private final JsonMapper json;

    public OpenAiCompatibleProvider(String id, String displayName, AiProperties.Provider cfg, Duration timeout, JsonMapper json) {
        this.id = id;
        this.displayName = displayName;
        this.cfg = cfg;
        this.timeout = timeout;
        this.json = json;
    }

    @Override public String id() { return id; }
    @Override public String displayName() { return displayName; }
    @Override public String model() { return cfg.model(); }
    @Override public boolean isLocal() { return false; }
    @Override public boolean configured() { return cfg.configured(); }

    @Override
    public String chat(List<ChatMessage> messages, Consumer<String> onText) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", cfg.model());
        body.put("messages", messages);
        body.put("temperature", 0.4);
        body.put("max_tokens", 1500);
        if ("openrouter".equals(id)) {
            // Only route to providers that don't collect (log or train on) request data.
            body.put("provider", Map.of("data_collection", "deny"));
        }
        var builder = HttpRequest.newBuilder(URI.create(cfg.baseUrl() + "/chat/completions"))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + cfg.apiKey());
        if ("openrouter".equals(id)) builder.header("X-OpenRouter-Title", "NOVA").header("X-OpenRouter-App-Visibility", "hidden");
        try {
            HttpResponse<String> res = Http.CLIENT.send(builder.POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) throw Http.failure(displayName, res);
            JsonNode root = json.readTree(res.body());
            String text = root.path("choices").path(0).path("message").path("content").asString("").strip();
            if (text.isEmpty()) throw new ProviderException(displayName + " returned an empty answer", (Duration) null);
            onText.accept(text);
            return text;
        } catch (IOException e) {
            throw new ProviderException(displayName + " unreachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderException("Interrupted", e);
        }
    }
}
