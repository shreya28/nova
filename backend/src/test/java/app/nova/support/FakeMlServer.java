package app.nova.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Stands in for the Python ML service in backend tests. Records every call; replies are set per test. */
public final class FakeMlServer {

    public static final String TOKEN = "test-ml-token-0123456789abcdefghijklmnopqrstuvwxyz";

    public record Call(String path, String authorization, JsonNode body) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final FakeMlServer INSTANCE = new FakeMlServer();
    private static final Map<String, String> DEFAULTS = Map.of(
            "/v1/predict/task-priority", "{\"model\":\"task-priority\",\"version\":\"1\",\"status\":\"INSUFFICIENT_DATA\",\"trainedOn\":0,\"reason\":\"Needs at least 30 tasks.\",\"metrics\":null,\"predictions\":[]}",
            "/v1/predict/task-duration", "{\"model\":\"task-duration\",\"version\":\"1\",\"status\":\"INSUFFICIENT_DATA\",\"trainedOn\":0,\"reason\":\"Needs at least 20 tasks.\",\"metrics\":null,\"predictions\":[]}",
            "/v1/detect/spending-anomalies", "{\"model\":\"spending-anomalies\",\"version\":\"1\",\"status\":\"INSUFFICIENT_DATA\",\"trainedOn\":0,\"reason\":\"Needs at least 20 expenses.\",\"anomalies\":[]}",
            "/v1/forecast/spending", "{\"model\":\"spending-forecast\",\"version\":\"1\",\"method\":\"RUN_RATE\",\"reason\":\"Needs 3 months.\",\"month\":\"2026-12\",\"spentMinor\":0,\"forecastMinor\":0,\"lowMinor\":0,\"highMinor\":0,\"historyMonths\":0,\"backtest\":null}");

    public final List<Call> calls = new CopyOnWriteArrayList<>();
    public final AtomicBoolean down = new AtomicBoolean(false);
    /** Per-path reply builders: request body → response JSON. */
    public final Map<String, Function<JsonNode, String>> replies = new ConcurrentHashMap<>();
    private final HttpServer server;

    private FakeMlServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/v1/", this::handle);
        server.start();
    }

    public static FakeMlServer get() { return INSTANCE; }

    public String url() { return "http://127.0.0.1:" + server.getAddress().getPort(); }

    public void reset() {
        calls.clear();
        down.set(false);
        replies.clear();
    }

    public List<Call> calls(String path) {
        return calls.stream().filter(c -> c.path().equals(path)).toList();
    }

    private void handle(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        JsonNode body = JSON.readTree(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        calls.add(new Call(path, ex.getRequestHeaders().getFirst("Authorization"), body));
        if (down.get()) {
            reply(ex, 503, "{\"error\":\"down\"}");
            return;
        }
        if (!("Bearer " + TOKEN).equals(ex.getRequestHeaders().getFirst("Authorization"))) {
            reply(ex, 401, "{\"error\":\"token\"}");
            return;
        }
        Function<JsonNode, String> custom = replies.get(path);
        String out = custom != null ? custom.apply(body) : DEFAULTS.get(path);
        reply(ex, out == null ? 404 : 200, out == null ? "{}" : out);
    }

    private static void reply(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
