package app.nova.intelligence.infrastructure.ai;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Google Gemini API (generateContent). Only ever receives GENERAL requests: Google's free tier may use submitted
 * content to improve its products, so nothing personal is sent here.
 */
public class GeminiProvider implements ChatProvider {

    private final AiProperties.Provider cfg;
    private final Duration timeout;
    private final JsonMapper json;

    public GeminiProvider(AiProperties.Provider cfg, Duration timeout, JsonMapper json) {
        this.cfg = cfg;
        this.timeout = timeout;
        this.json = json;
    }

    @Override public String id() { return "gemini"; }
    @Override public String displayName() { return "Google Gemini"; }
    @Override public String model() { return cfg.model(); }
    @Override public boolean isLocal() { return false; }
    @Override public boolean configured() { return cfg.configured(); }

    @Override
    public String chat(List<ChatMessage> messages, Consumer<String> onText) {
        StringBuilder system = new StringBuilder();
        List<Map<String, Object>> contents = new ArrayList<>();
        for (ChatMessage m : messages) {
            if ("system".equals(m.role())) {
                system.append(m.content()).append('\n');
            } else {
                contents.add(Map.of("role", "assistant".equals(m.role()) ? "model" : "user", "parts", List.of(Map.of("text", m.content()))));
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        if (!system.isEmpty()) body.put("systemInstruction", Map.of("parts", List.of(Map.of("text", system.toString().strip()))));
        body.put("contents", contents);
        body.put("generationConfig", Map.of("temperature", 0.4, "maxOutputTokens", 1500));
        String url = cfg.baseUrl() + "/models/" + URLEncoder.encode(cfg.model(), StandardCharsets.UTF_8) + ":generateContent";
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(timeout)
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", cfg.apiKey()) // header, not query string, so the key never lands in URL logs
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        try {
            HttpResponse<String> res = Http.CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) throw Http.failure(displayName(), res);
            StringBuilder text = new StringBuilder();
            for (JsonNode part : json.readTree(res.body()).path("candidates").path(0).path("content").path("parts")) {
                text.append(part.path("text").asString(""));
            }
            String out = text.toString().strip();
            if (out.isEmpty()) throw new ProviderException("Gemini returned an empty answer", (Duration) null);
            onText.accept(out);
            return out;
        } catch (IOException e) {
            throw new ProviderException("Gemini unreachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderException("Interrupted", e);
        }
    }
}
