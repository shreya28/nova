package app.nova.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stands in for Ollama, Groq (OpenAI-compatible) and Gemini in tests, so no real model or API key is needed.
 * Embeddings are a deterministic bag of words, so texts that share words are similar.
 */
public final class FakeAiServer {

    public record Call(String provider, String path, String body, String apiKeyHeader, String query) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final FakeAiServer INSTANCE = new FakeAiServer();

    public final List<Call> calls = new CopyOnWriteArrayList<>();
    public final AtomicBoolean localDown = new AtomicBoolean(false);
    public final AtomicInteger groqStatus = new AtomicInteger(200);
    /** Replies to structured (agent planning) calls, in order; when empty, an empty plan. */
    public final java.util.concurrent.ConcurrentLinkedQueue<String> plans = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final HttpServer server;

    private FakeAiServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/ollama/api/chat", this::ollamaChat);
        server.createContext("/ollama/api/embed", this::ollamaEmbed);
        server.createContext("/ollama/api/tags", ex -> reply(ex, 200, "{\"models\":[{\"name\":\"granite4.1:3b\"},{\"name\":\"nomic-embed-text:v1.5\"}]}"));
        server.createContext("/groq/chat/completions", this::groq);
        server.createContext("/gemini/", this::gemini);
        server.start();
    }

    public static FakeAiServer get() { return INSTANCE; }

    public String url(String prefix) { return "http://127.0.0.1:" + server.getAddress().getPort() + "/" + prefix; }

    public void reset() {
        calls.clear();
        localDown.set(false);
        groqStatus.set(200);
        plans.clear();
    }

    public List<Call> calls(String provider) {
        return calls.stream().filter(c -> c.provider().equals(provider)).toList();
    }

    private static String body(HttpExchange ex) throws IOException {
        return new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private void ollamaChat(HttpExchange ex) throws IOException {
        String body = body(ex);
        calls.add(new Call("local", "chat", body, null, null));
        if (localDown.get()) {
            reply(ex, 500, "{\"error\":\"down\"}");
            return;
        }
        if (JSON.readTree(body).has("format")) {
            String plan = plans.poll();
            reply(ex, 200, JSON.writeValueAsString(java.util.Map.of("message", java.util.Map.of("role", "assistant", "content", plan == null ? "{\"steps\":[]}" : plan), "done", true)));
            return;
        }
        ex.getResponseHeaders().add("Content-Type", "application/x-ndjson");
        ex.sendResponseHeaders(200, 0);
        try (OutputStream out = ex.getResponseBody()) {
            for (String piece : new String[] {"Local", " answer", "."}) {
                out.write(("{\"message\":{\"role\":\"assistant\",\"content\":\"" + piece + "\"},\"done\":false}\n").getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
            out.write("{\"message\":{\"role\":\"assistant\",\"content\":\"\"},\"done\":true}\n".getBytes(StandardCharsets.UTF_8));
        }
    }

    private void ollamaEmbed(HttpExchange ex) throws IOException {
        String body = body(ex);
        calls.add(new Call("local", "embed", body, null, null));
        if (localDown.get()) {
            reply(ex, 500, "{\"error\":\"down\"}");
            return;
        }
        StringBuilder sb = new StringBuilder("{\"embeddings\":[");
        JsonNode input = JSON.readTree(body).path("input");
        for (int i = 0; i < input.size(); i++) {
            if (i > 0) sb.append(',');
            float[] v = embed(input.get(i).asString());
            sb.append('[');
            for (int j = 0; j < v.length; j++) {
                if (j > 0) sb.append(',');
                sb.append(v[j]);
            }
            sb.append(']');
        }
        reply(ex, 200, sb.append("]}").toString());
    }

    static float[] embed(String text) {
        float[] v = new float[768];
        String t = text.replaceFirst("^search_(document|query): ", "").toLowerCase(Locale.ROOT);
        for (String w : t.split("[^a-z0-9]+")) {
            if (w.length() < 3) continue;
            v[Math.floorMod(w.hashCode(), 768)] += 1f;
        }
        double norm = 0;
        for (float f : v) norm += f * f;
        if (norm == 0) {
            v[0] = 1f;
            return v;
        }
        float n = (float) Math.sqrt(norm);
        for (int i = 0; i < v.length; i++) v[i] /= n;
        return v;
    }

    private void groq(HttpExchange ex) throws IOException {
        calls.add(new Call("groq", "chat", body(ex), ex.getRequestHeaders().getFirst("Authorization"), ex.getRequestURI().getQuery()));
        int status = groqStatus.get();
        if (status != 200) {
            ex.getResponseHeaders().add("Retry-After", "1");
            reply(ex, status, "{\"error\":{\"message\":\"rate limited\"}}");
            return;
        }
        reply(ex, 200, "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"Cloud answer from Groq.\"}}]}");
    }

    private void gemini(HttpExchange ex) throws IOException {
        calls.add(new Call("gemini", ex.getRequestURI().getPath(), body(ex), ex.getRequestHeaders().getFirst("x-goog-api-key"), ex.getRequestURI().getQuery()));
        reply(ex, 200, "{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"text\":\"Cloud answer from Gemini.\"}]}}]}");
    }

    private static void reply(HttpExchange ex, int status, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(b);
        }
    }
}
