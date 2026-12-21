package app.nova.intelligence.infrastructure.ai;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The local model server (Ollama). Personal data is only ever sent here, and it runs on this machine. */
@Component
public class OllamaClient implements ChatProvider {

    public static final int EMBEDDING_DIMENSIONS = 768;

    private final AiProperties.Local cfg;
    private final JsonMapper json;

    public OllamaClient(AiProperties props, JsonMapper json) {
        this.cfg = props.local();
        this.json = json;
    }

    @Override public String id() { return "local"; }
    @Override public String displayName() { return "On this device"; }
    @Override public String model() { return cfg.chatModel(); }
    @Override public boolean isLocal() { return true; }
    @Override public boolean configured() { return cfg.baseUrl() != null && !cfg.baseUrl().isBlank(); }

    public String embeddingModel() { return cfg.embeddingModel(); }

    @Override
    public String chat(List<ChatMessage> messages, Consumer<String> onText) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", cfg.chatModel());
        body.put("messages", messages);
        body.put("stream", true);
        body.put("options", Map.of("temperature", 0.3, "num_ctx", 8192));
        HttpRequest req = HttpRequest.newBuilder(URI.create(cfg.baseUrl() + "/api/chat"))
                .timeout(cfg.timeout()).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        StringBuilder full = new StringBuilder();
        try {
            HttpResponse<java.io.InputStream> res = Http.CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (res.statusCode() != 200) {
                res.body().close();
                throw Http.failure("Local model", res);
            }
            try (var reader = new BufferedReader(new InputStreamReader(res.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.isBlank()) continue;
                    JsonNode node = json.readTree(line);
                    if (node.has("error")) throw new ProviderException("Local model error", (Duration) null);
                    String piece = node.path("message").path("content").asString("");
                    if (!piece.isEmpty()) {
                        full.append(piece);
                        onText.accept(piece);
                    }
                    if (node.path("done").asBoolean(false)) break;
                }
            }
        } catch (IOException e) {
            throw new ProviderException("Local model unreachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderException("Interrupted", e);
        }
        return full.toString();
    }

    /**
     * One non-streaming call whose output must match {@code schema} (Ollama structured outputs). Temperature 0, so
     * the same request gives the same plan. Returns the raw JSON text; callers must still validate it.
     */
    public String chatStructured(List<ChatMessage> messages, Map<String, Object> schema, int maxTokens) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", cfg.chatModel());
        body.put("messages", messages);
        body.put("stream", false);
        body.put("format", schema);
        body.put("options", Map.of("temperature", 0, "num_ctx", 8192, "num_predict", maxTokens));
        HttpRequest req = HttpRequest.newBuilder(URI.create(cfg.baseUrl() + "/api/chat"))
                .timeout(cfg.timeout()).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        try {
            HttpResponse<String> res = Http.CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) throw Http.failure("Local model", res);
            JsonNode node = json.readTree(res.body());
            if (node.has("error")) throw new ProviderException("Local model error", (Duration) null);
            return node.path("message").path("content").asString("");
        } catch (IOException e) {
            throw new ProviderException("Local model unreachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderException("Interrupted", e);
        }
    }

    /** Embeds texts with the local embedding model. Each vector has {@link #EMBEDDING_DIMENSIONS} entries. */
    public List<float[]> embed(List<String> inputs) {
        if (inputs.isEmpty()) return List.of();
        Map<String, Object> body = Map.of("model", cfg.embeddingModel(), "input", inputs, "truncate", true);
        HttpRequest req = HttpRequest.newBuilder(URI.create(cfg.baseUrl() + "/api/embed"))
                .timeout(Duration.ofSeconds(120)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        try {
            HttpResponse<String> res = Http.CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) throw Http.failure("Local embedding model", res);
            JsonNode arr = json.readTree(res.body()).path("embeddings");
            List<float[]> out = new ArrayList<>(arr.size());
            for (JsonNode v : arr) {
                if (v.size() != EMBEDDING_DIMENSIONS) throw new ProviderException("Embedding has " + v.size() + " dimensions, expected " + EMBEDDING_DIMENSIONS, (Duration) null);
                float[] f = new float[v.size()];
                for (int i = 0; i < f.length; i++) f[i] = (float) v.get(i).asDouble();
                out.add(f);
            }
            if (out.size() != inputs.size()) throw new ProviderException("Embedding count mismatch", (Duration) null);
            return out;
        } catch (IOException e) {
            throw new ProviderException("Local embedding model unreachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderException("Interrupted", e);
        }
    }

    /** Names of the models installed locally, or empty if the server can't be reached. */
    public java.util.Optional<List<String>> installedModels() {
        HttpRequest req = HttpRequest.newBuilder(URI.create(cfg.baseUrl() + "/api/tags")).timeout(Duration.ofSeconds(3)).GET().build();
        try {
            HttpResponse<String> res = Http.CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) return java.util.Optional.empty();
            List<String> names = new ArrayList<>();
            for (JsonNode m : json.readTree(res.body()).path("models")) names.add(m.path("name").asString(""));
            return java.util.Optional.of(names);
        } catch (IOException e) {
            return java.util.Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return java.util.Optional.empty();
        }
    }
}
