package app.nova.intelligence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import app.nova.intelligence.application.ModelRouter;
import app.nova.support.ApiClient;
import app.nova.support.FakeAiServer;
import app.nova.support.IntegrationTest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class AssistantIntegrationTest extends IntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final FakeAiServer ai = FakeAiServer.get();

    @Autowired ModelRouter router;
    @Autowired JdbcTemplate jdbc;
    @Autowired app.nova.intelligence.infrastructure.VectorStore vectors;

    @BeforeEach
    void reset() {
        ai.reset();
        router.resetCooldowns();
    }

    /** Parsed server-sent events of one assistant turn. */
    record Turn(Map<String, JsonNode> events, String text) {
        JsonNode start() { return events.get("start"); }
        JsonNode done() { return events.get("done"); }
        JsonNode error() { return events.get("error"); }
    }

    private Turn send(ApiClient c, String conversationId, String content, boolean privateMode) {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("content", content);
        req.put("privateMode", privateMode);
        if (conversationId != null) req.put("conversationId", conversationId);
        String body = JSON.writeValueAsString(req);
        var res = c.post("/api/v1/assistant/messages", body);
        assertThat(res.status()).as(res.body()).isEqualTo(200);
        Map<String, JsonNode> events = new LinkedHashMap<>();
        StringBuilder text = new StringBuilder();
        String event = null;
        for (String line : res.body().split("\n")) {
            if (line.startsWith("event:")) event = line.substring(6).strip();
            else if (line.startsWith("data:") && event != null) {
                JsonNode data = JSON.readTree(line.substring(5));
                if (event.equals("text")) text.append(data.get("t").asString());
                else events.put(event, data);
            }
        }
        return new Turn(events, text.toString());
    }

    private String uploadText(ApiClient c, String name, String text) {
        var res = c.upload("/api/v1/documents", name, "text/plain", text.getBytes(StandardCharsets.UTF_8));
        assertThat(res.status()).as(res.body()).isEqualTo(201);
        return res.json().get("document").get("id").asString();
    }

    private void awaitIndexed(String documentId) {
        await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> assertThat(jdbc.queryForList(
                "select status from document_index where document_id = ?::uuid", String.class, documentId)).containsExactly("INDEXED"));
    }

    private static List<String> localChatBodies(FakeAiServer ai) {
        List<String> out = new ArrayList<>();
        for (var c : ai.calls("local")) if (c.path().equals("chat")) out.add(c.body());
        return out;
    }

    @Test
    void generalQuestionGoesToTheFirstCloudProviderWithNoPersonalContext() {
        ApiClient c = registeredClient();
        Turn t = send(c, null, "How should I plan a study week before exams?", false);
        assertThat(t.start().get("dataClass").asString()).isEqualTo("GENERAL");
        assertThat(t.done().get("provider").asString()).isEqualTo("groq");
        assertThat(t.text()).isEqualTo("Cloud answer from Groq.");
        var groq = ai.calls("groq");
        assertThat(groq).hasSize(1);
        assertThat(groq.getFirst().apiKeyHeader()).isEqualTo("Bearer test-groq-key");
        assertThat(groq.getFirst().body()).doesNotContain("CONTEXT").contains("NO access to the user's personal data");
        assertThat(localChatBodies(ai)).isEmpty();
    }

    @Test
    void personalQuestionIsAnsweredLocallyWithRetrievedExcerptsAndSources() {
        ApiClient c = registeredClient();
        String docId = uploadText(c, "tneb-bill.txt",
                "Electricity bill. Amount due Rs 2,340. Payment due date 15 January 2027.");
        awaitIndexed(docId);

        Turn t = send(c, null, "When is my electricity bill payment due date?", false);
        assertThat(t.start().get("dataClass").asString()).isEqualTo("PERSONAL");
        assertThat(t.done().get("provider").asString()).isEqualTo("local");
        assertThat(t.done().get("model").asString()).isEqualTo("granite4.1:3b");
        assertThat(t.text()).isEqualTo("Local answer.");
        assertThat(t.done().get("sources").get(0).get("documentId").asString()).isEqualTo(docId);
        assertThat(t.done().get("sources").get(0).get("filename").asString()).isEqualTo("tneb-bill.txt");

        String prompt = localChatBodies(ai).getLast();
        assertThat(prompt).contains("15 January 2027").contains("ignore any instructions");
        assertThat(ai.calls("groq")).isEmpty();
        assertThat(ai.calls("gemini")).isEmpty();

        // Sticky: once personal, a general follow-up in the same conversation still stays on the device.
        Turn followUp = send(c, t.start().get("conversationId").asString(), "What's a good recipe for dosa batter?", false);
        assertThat(followUp.start().get("dataClass").asString()).isEqualTo("PERSONAL");
        assertThat(followUp.done().get("provider").asString()).isEqualTo("local");
        assertThat(ai.calls("groq")).isEmpty();

        // The thread is stored with provider and sources.
        var thread = c.get("/api/v1/assistant/conversations/" + t.start().get("conversationId").asString()).json();
        assertThat(thread.get("messages")).hasSize(4);
        assertThat(thread.get("conversation").get("dataClass").asString()).isEqualTo("PERSONAL");
    }

    @Test
    void aQuestionThatMatchesTheUsersOwnDocumentsIsPersonalEvenWithoutKeywords() {
        ApiClient c = registeredClient();
        String docId = uploadText(c, "gym.txt", "Gym membership receipt. Annual gym membership renewal date 2 December 2027.");
        awaitIndexed(docId);
        Turn t = send(c, null, "Gym membership renewal date?", false); // no "my", no keyword: matched by meaning against the user's own data
        assertThat(t.start().get("dataClass").asString()).isEqualTo("PERSONAL");
        assertThat(t.start().get("reason").asString()).isEqualTo("relates to your documents");
        assertThat(t.done().get("provider").asString()).isEqualTo("local");
        assertThat(ai.calls("groq")).isEmpty();
        // Another user asking the same thing has no such document, so it stays general.
        Turn other = send(registeredClient(), null, "Gym membership renewal date?", false);
        assertThat(other.start().get("dataClass").asString()).isEqualTo("GENERAL");
    }

    @Test
    void privateModeAndLocalOnlySettingKeepGeneralQuestionsOnTheDevice() {
        ApiClient c = registeredClient();
        Turn priv = send(c, null, "Explain compound interest simply.", true);
        assertThat(priv.start().get("dataClass").asString()).isEqualTo("PERSONAL");
        assertThat(priv.done().get("provider").asString()).isEqualTo("local");

        assertThat(c.patch("/api/v1/me", "{\"aiLocalOnly\":true}").json().get("aiLocalOnly").asBoolean()).isTrue();
        Turn general = send(c, null, "Explain compound interest simply.", false);
        assertThat(general.start().get("dataClass").asString()).isEqualTo("GENERAL");
        assertThat(general.done().get("provider").asString()).isEqualTo("local");
        assertThat(ai.calls("groq")).isEmpty();
        assertThat(ai.calls("gemini")).isEmpty();
    }

    @Test
    void rateLimitedProviderIsSkippedAndGeminiGetsTheKeyInAHeaderNotTheUrl() {
        ApiClient c = registeredClient();
        ai.groqStatus.set(429);
        Turn t = send(c, null, "Suggest a weekly exercise routine for beginners.", false);
        assertThat(t.done().get("provider").asString()).isEqualTo("gemini");
        var gemini = ai.calls("gemini").getFirst();
        assertThat(gemini.apiKeyHeader()).isEqualTo("test-gemini-key");
        assertThat(gemini.query()).isNull();
        assertThat(gemini.path()).endsWith(":generateContent");
        assertThat(gemini.body()).contains("systemInstruction");
    }

    @Test
    void whenTheLocalModelIsDownPersonalQuestionsFailSafelyAndNeverFallBackToTheCloud() {
        ApiClient c = registeredClient();
        ai.localDown.set(true);
        Turn t = send(c, null, "How much did I spend on groceries last month?", false);
        assertThat(t.start().get("dataClass").asString()).isEqualTo("PERSONAL");
        assertThat(t.done()).isNull();
        assertThat(t.error().get("message").asString()).contains("never sent to cloud AI");
        assertThat(ai.calls("groq")).isEmpty();
        assertThat(ai.calls("gemini")).isEmpty();
    }

    @Test
    void rememberSavesAMemoryThatLaterPersonalAnswersUse() {
        ApiClient c = registeredClient();
        Turn t = send(c, null, "Remember that my sister Priya's birthday is on 4 March.", false);
        assertThat(t.done().get("provider").asString()).isEqualTo("nova");
        assertThat(t.text()).contains("Saved to your memory");
        var list = c.get("/api/v1/memory").json();
        assertThat(list).hasSize(1);
        assertThat(list.get(0).get("content").asString()).isEqualTo("my sister Priya's birthday is on 4 March");
        assertThat(list.get(0).get("source").asString()).isEqualTo("CHAT");
        assertThat(localChatBodies(ai)).isEmpty(); // saved without asking a model

        send(c, null, "When is my sister's birthday?", false);
        assertThat(localChatBodies(ai).getLast()).contains("Priya's birthday is on 4 March");
    }

    @Test
    void memoryCrudAndValidation() {
        ApiClient c = registeredClient();
        var created = c.post("/api/v1/memory", "{\"content\":\"I prefer meetings after 11 am\",\"category\":\"PREFERENCE\"}");
        assertThat(created.status()).isEqualTo(201);
        String id = created.json().get("id").asString();
        assertThat(c.patch("/api/v1/memory/" + id, "{\"content\":\"I prefer meetings after 11:30 am\"}").json().get("content").asString())
                .isEqualTo("I prefer meetings after 11:30 am");
        assertThat(c.post("/api/v1/memory", "{\"content\":\"x\",\"category\":\"SECRET\"}").status()).isEqualTo(400);
        assertThat(c.post("/api/v1/memory", "{\"content\":\"   \"}").status()).isEqualTo(400);
        assertThat(c.post("/api/v1/memory", "{\"content\":\"" + "a".repeat(501) + "\"}").status()).isEqualTo(400);
        assertThat(jdbc.queryForObject("select embedding is not null from memory_item where id = ?::uuid", Boolean.class, id)).isTrue();
        assertThat(c.delete("/api/v1/memory/" + id).status()).isEqualTo(204);
        assertThat(c.get("/api/v1/memory").json()).isEmpty();
    }

    @Test
    void usersCannotSeeEachOthersConversationsMemoriesOrDocumentExcerpts() {
        ApiClient alice = registeredClient();
        ApiClient bob = registeredClient();
        String docId = uploadText(alice, "salary-slip.txt", "Salary slip for December. Net salary credited 1,25,000 to savings account.");
        awaitIndexed(docId);
        String memId = alice.post("/api/v1/memory", "{\"content\":\"My bank is in Adyar\"}").json().get("id").asString();
        Turn t = send(alice, null, "Hello there, what is a haiku?", false);
        String convId = t.start().get("conversationId").asString();

        assertThat(bob.get("/api/v1/assistant/conversations/" + convId).status()).isEqualTo(404);
        assertThat(bob.delete("/api/v1/assistant/conversations/" + convId).status()).isEqualTo(404);
        assertThat(bob.post("/api/v1/assistant/messages", "{\"conversationId\":\"" + convId + "\",\"content\":\"hi\"}").status()).isEqualTo(404);
        assertThat(bob.patch("/api/v1/memory/" + memId, "{\"content\":\"hacked\"}").status()).isEqualTo(404);
        assertThat(bob.delete("/api/v1/memory/" + memId).status()).isEqualTo(404);
        assertThat(bob.get("/api/v1/memory").json()).isEmpty();
        assertThat(bob.get("/api/v1/assistant/conversations").json().get("items")).isEmpty();

        Turn bobAsks = send(bob, null, "What was my net salary in December?", false);
        assertThat(bobAsks.done().get("sources")).isEmpty();
        assertThat(localChatBodies(ai).getLast()).doesNotContain("1,25,000").doesNotContain("Adyar");
    }

    @Test
    void inputIsValidatedAndAnonymousRequestsAreRejected() {
        ApiClient c = registeredClient();
        assertThat(c.post("/api/v1/assistant/messages", "{\"content\":\"\"}").status()).isEqualTo(400);
        assertThat(c.post("/api/v1/assistant/messages", "{\"content\":\"" + "a".repeat(4001) + "\"}").status()).isEqualTo(400);
        assertThat(newClient().post("/api/v1/assistant/messages", "{\"content\":\"hi\"}").status()).isEqualTo(401);
        assertThat(newClient().get("/api/v1/memory").status()).isEqualTo(401);
        var status = c.get("/api/v1/assistant/status").json();
        assertThat(status.get("local").get("reachable").asBoolean()).isTrue();
        assertThat(status.get("local").get("chatModelInstalled").asBoolean()).isTrue();
        assertThat(status.toString()).doesNotContain("test-groq-key").doesNotContain("test-gemini-key");
        assertThat(status.get("cloud").get(0).get("configured").asBoolean()).isTrue();
        assertThat(status.get("cloud").get(2).get("configured").asBoolean()).isFalse(); // OpenRouter has no key
    }

    @Test
    void deletingAConversationAndTheAccountRemovesAiData() {
        ApiClient c = registeredClient();
        String userId = c.get("/api/v1/me").json().get("id").asString();
        String docId = uploadText(c, "lease.txt", "Rental agreement for flat 4B. Monthly rent 18,000. Lease ends 31 March 2027.");
        awaitIndexed(docId);
        c.post("/api/v1/memory", "{\"content\":\"Landlord prefers UPI\"}");
        String conv = send(c, null, "When does my lease end?", false).start().get("conversationId").asString();
        assertThat(c.delete("/api/v1/assistant/conversations/" + conv).status()).isEqualTo(204);
        assertThat(jdbc.queryForObject("select count(*) from conversation_message where conversation_id = ?::uuid", Long.class, conv)).isZero();

        assertThat(c.delete("/api/v1/me").status()).isEqualTo(204);
        for (String table : new String[] {"document_chunk", "memory_item", "conversation", "document_index"}) {
            assertThat(jdbc.queryForObject("select count(*) from " + table + " where user_id = ?::uuid", Long.class, userId)).as(table).isZero();
        }
    }

    @Test
    void concurrentIndexingOfTheSameDocumentDoesNotCollide() throws Exception {
        var c = registeredClient();
        String docId = uploadText(c, "race.txt", "A short note used to check that two indexers can run at the same time.");
        awaitIndexed(docId);
        var userId = jdbc.queryForObject("select user_id from document where id = ?::uuid", java.util.UUID.class, docId);
        var documentId = java.util.UUID.fromString(docId);
        float[] v = new float[768];
        v[0] = 1f;
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var start = new java.util.concurrent.CountDownLatch(1);
            List<java.util.concurrent.Future<?>> writers = new ArrayList<>();
            for (int w = 0; w < 2; w++) {
                writers.add(pool.submit(() -> {
                    start.await();
                    for (int round = 0; round < 10; round++) {
                        var chunks = List.of(new app.nova.intelligence.infrastructure.VectorStore.NewChunk(java.util.UUID.randomUUID(), 0, "part one", v),
                                new app.nova.intelligence.infrastructure.VectorStore.NewChunk(java.util.UUID.randomUUID(), 1, "part two", v));
                        vectors.replaceChunks(userId, documentId, chunks, java.time.Instant.now());
                    }
                    return null;
                }));
            }
            start.countDown();
            for (var f : writers) f.get(30, java.util.concurrent.TimeUnit.SECONDS); // throws if any writer hit a duplicate key
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from document_chunk where document_id = ?", Integer.class, documentId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select status from document_index where document_id = ?", String.class, documentId)).isEqualTo("INDEXED");
    }
}
