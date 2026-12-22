package app.nova.insights;

import static org.assertj.core.api.Assertions.assertThat;

import app.nova.support.ApiClient;
import app.nova.support.FakeAiServer;
import app.nova.support.FakeMlServer;
import app.nova.support.IntegrationTest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class InsightsIntegrationTest extends IntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private final FakeMlServer ml = FakeMlServer.get();

    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void reset() {
        ml.reset();
        FakeAiServer.get().reset();
    }

    private ApiClient user() {
        ApiClient c = registeredClient();
        assertThat(c.patch("/api/v1/me", "{\"timezone\":\"Asia/Kolkata\"}").status()).isEqualTo(200);
        return c;
    }

    private static String id(ApiClient.Response r) {
        assertThat(r.status()).as(r.body()).isIn(200, 201);
        return r.json().get("id").asString();
    }

    private String expense(ApiClient c, LocalDate on, long minor, String category, String description) {
        return id(c.post("/api/v1/finance/transactions", JSON.writeValueAsString(Map.of(
                "occurredOn", on.toString(), "amountMinor", minor, "direction", "EXPENSE", "category", category, "description", description))));
    }

    private String task(ApiClient c, String title, Integer minutes, Instant due) {
        var body = new java.util.LinkedHashMap<String, Object>();
        body.put("title", title);
        if (minutes != null) body.put("estimatedMinutes", minutes);
        if (due != null) body.put("dueAt", due.toString());
        return id(c.post("/api/v1/tasks", JSON.writeValueAsString(body)));
    }

    private JsonNode suggest(ApiClient c, String title, Instant due) {
        var body = new java.util.LinkedHashMap<String, Object>();
        body.put("title", title);
        if (due != null) body.put("dueAt", due.toString());
        var r = c.post("/api/v1/insights/task-suggestion", JSON.writeValueAsString(body));
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        return r.json();
    }

    @Test
    void taskSuggestionsUseTheModelWhenItBeatsTheBaselineAndSendOnlyMinimalData() {
        ApiClient c = user();
        id(c.post("/api/v1/tasks", "{\"title\":\"Renew car insurance\",\"notes\":\"Policy no. SAMPLE-123, call the agent\",\"priority\":1}"));
        ml.replies.put("/v1/predict/task-priority", b -> """
                {"model":"task-priority","version":"1","status":"TRAINED","trainedOn":42,"reason":"ok",
                 "metrics":{"accuracy":0.71,"macroF1":0.6,"baselineAccuracy":0.4,"folds":5},"predictions":[{"priority":1,"confidence":0.82}]}""");
        ml.replies.put("/v1/predict/task-duration", b -> """
                {"model":"task-duration","version":"1","status":"TRAINED","trainedOn":30,"reason":"ok",
                 "metrics":{"maeMinutes":9.5,"baselineMaeMinutes":21.0,"folds":5},"predictions":[{"minutes":45}]}""");

        JsonNode s = suggest(c, "Renew bike insurance", null);
        assertThat(s.get("priority").asInt()).isEqualTo(1);
        assertThat(s.get("priorityMethod").asString()).isEqualTo("ML");
        assertThat(s.get("priorityWhy").asString()).contains("42 tasks").contains("71%").contains("40%");
        assertThat(s.get("minutes").asInt()).isEqualTo(45);
        assertThat(s.get("minutesWhy").asString()).contains("off by 10 min").contains("21 min");

        var call = ml.calls("/v1/predict/task-priority").getFirst();
        assertThat(call.authorization()).isEqualTo("Bearer " + FakeMlServer.TOKEN);
        String sent = call.body().toString();
        assertThat(sent).contains("Renew car insurance").doesNotContain("SAMPLE-123").doesNotContain("notes");
        assertThat(call.body().get("history").get(0).properties()).extracting(Map.Entry::getKey)
                .containsExactlyInAnyOrder("title", "dueInDays", "priority", "estimatedMinutes");

        // The evaluation is kept so the Insights page can show how each model is doing.
        JsonNode models = c.get("/api/v1/insights/models").json();
        JsonNode p = find(models, "task-priority");
        assertThat(p.get("status").asString()).isEqualTo("TRAINED");
        assertThat(p.get("trainedOn").asInt()).isEqualTo(42);
        assertThat(p.get("metrics").get("baselineAccuracy").asDouble()).isEqualTo(0.4);
        assertThat(find(models, "spending-forecast").get("status").asString()).isEqualTo("NOT_EVALUATED");
    }

    @Test
    void withoutAGoodModelOrWithTheServiceDownSuggestionsComeFromLabelledRules() {
        ApiClient c = user();
        // Default fake replies: not enough data.
        assertThat(suggest(c, "Water the plants", null).get("priority").isNull()).isTrue();
        assertThat(suggest(c, "Urgent: renew insurance", null).get("priorityMethod").asString()).isEqualTo("RULES");
        for (int m : new int[] {20, 30, 90}) task(c, "Task " + m, m, null);

        ml.down.set(true);
        JsonNode s = suggest(c, "Send the report", Instant.now().plus(3, ChronoUnit.HOURS));
        assertThat(s.get("priority").asInt()).isEqualTo(2);
        assertThat(s.get("priorityWhy").asString()).isEqualTo("It's due within a day.");
        assertThat(s.get("minutes").asInt()).isEqualTo(30);
        assertThat(s.get("minutesMethod").asString()).isEqualTo("RULES");
        assertThat(s.get("minutesWhy").asString()).contains("3 estimates");
    }

    @Test
    void unusualSpendingIsExplainedInRupeesCanBeDismissedAndNeverSendsDescriptions() {
        ApiClient c = user();
        LocalDate today = LocalDate.now(IST);
        List<String> ids = new ArrayList<>();
        for (int i = 1; i <= 6; i++) ids.add(expense(c, today.minusDays(i * 7L), 45000, "Dining", "Sample café visit " + i));
        String big = expense(c, today.minusDays(2), 450000, "Dining", "Sample anniversary dinner");
        ml.replies.put("/v1/detect/spending-anomalies", body -> {
            // Answer like the real service: flag the largest amount.
            JsonNode largest = null;
            for (JsonNode t : body.get("transactions")) if (largest == null || t.get("amountMinor").asLong() > largest.get("amountMinor").asLong()) largest = t;
            return """
                    {"model":"spending-anomalies","version":"1","status":"TRAINED","trainedOn":%d,"reason":"ok",
                     "anomalies":[{"id":"%s","reason":"UNUSUAL_FOR_CATEGORY","score":0.2,"ratio":10.0,"categoryMedianMinor":45000,"categoryCount":7}]}"""
                    .formatted(body.get("transactions").size(), largest.get("id").asString());
        });

        JsonNode report = c.get("/api/v1/insights/anomalies").json();
        assertThat(report.get("method").asString()).isEqualTo("ML");
        assertThat(report.get("items")).hasSize(1);
        JsonNode item = report.get("items").get(0);
        assertThat(item.get("transactionId").asString()).isEqualTo(big);
        assertThat(item.get("description").asString()).isEqualTo("Sample anniversary dinner");
        assertThat(item.get("why").asString()).isEqualTo("₹4,500 is 10× your usual Dining spend (₹450).");

        JsonNode sent = ml.calls("/v1/detect/spending-anomalies").getFirst().body();
        assertThat(sent.toString()).doesNotContain("Sample").doesNotContain("description");
        assertThat(sent.get("scoreFrom").asString()).isEqualTo(today.minusDays(60).toString());

        // Someone else can't dismiss it; the owner can, and then it's gone.
        assertThat(user().post("/api/v1/insights/anomalies/" + big + "/dismiss", "").status()).isEqualTo(404);
        assertThat(c.post("/api/v1/insights/anomalies/" + big + "/dismiss", "").status()).isEqualTo(204);
        assertThat(c.post("/api/v1/insights/anomalies/" + big + "/dismiss", "").status()).isEqualTo(204); // idempotent
        assertThat(c.get("/api/v1/insights/anomalies").json().get("items")).isEmpty();

        // ML down: a simple, labelled rule still finds 3×-or-more spends (the dismissed one stays hidden).
        String other = expense(c, today.minusDays(1), 300000, "Dining", "Sample team lunch");
        ml.down.set(true);
        JsonNode rules = c.get("/api/v1/insights/anomalies").json();
        assertThat(rules.get("method").asString()).isEqualTo("RULES");
        assertThat(rules.get("note").asString()).contains("isn't available");
        assertThat(rules.get("items")).extracting(n -> n.get("transactionId").asString()).containsExactly(other);
    }

    @Test
    void forecastPassesThroughTheModelAndFallsBackToRunRate() {
        ApiClient c = user();
        LocalDate today = LocalDate.now(IST);
        expense(c, today, 120000, "Groceries", "Sample groceries");
        ml.replies.put("/v1/forecast/spending", body -> """
                {"model":"spending-forecast","version":"1","method":"SEASONAL_RATIO","reason":"Based on your months.","month":"%s",
                 "spentMinor":120000,"forecastMinor":3000000,"lowMinor":2500000,"highMinor":3400000,"historyMonths":5,
                 "backtest":{"points":12,"mape":0.08,"runRateMape":0.31}}""".formatted(today.toString().substring(0, 7)));
        JsonNode f = c.get("/api/v1/insights/forecast").json();
        assertThat(f.get("method").asString()).isEqualTo("ML");
        assertThat(f.get("approach").asString()).isEqualTo("SEASONAL_RATIO");
        assertThat(f.get("backtestMape").asDouble()).isEqualTo(0.08);
        JsonNode sent = ml.calls("/v1/forecast/spending").getFirst().body();
        assertThat(sent.get("asOf").asString()).isEqualTo(today.toString());
        assertThat(sent.get("daily").get(0).get("amountMinor").asLong()).isEqualTo(120000);
        assertThat(find(c.get("/api/v1/insights/models").json(), "spending-forecast").get("metrics").get("runRateMape").asDouble()).isEqualTo(0.31);

        ml.down.set(true);
        JsonNode rr = c.get("/api/v1/insights/forecast").json();
        assertThat(rr.get("method").asString()).isEqualTo("RULES");
        assertThat(rr.get("spentMinor").asLong()).isEqualTo(120000);
        assertThat(rr.get("forecastMinor").asLong()).isEqualTo(Math.round(120000.0 / today.getDayOfMonth() * today.lengthOfMonth()));
    }

    @Test
    void workloadComparesTasksWithFreeTimeAndPatternsNeedEnoughHistory() {
        ApiClient c = user();
        LocalDate tomorrow = LocalDate.now(IST).plusDays(1);
        // A full day of events from 08:00 to 20:00 leaves one free hour (20:00–21:00) for 3 hours of tasks.
        Instant start = tomorrow.atTime(8, 0).atZone(IST).toInstant();
        assertThat(c.post("/api/v1/calendar/events", JSON.writeValueAsString(Map.of("title", "Sample offsite",
                "startsAt", start.toString(), "endsAt", start.plus(12, ChronoUnit.HOURS).toString()))).status()).isEqualTo(201);
        Instant due = tomorrow.atTime(18, 0).atZone(IST).toInstant();
        task(c, "Write the sample report", 120, due);
        task(c, "Prepare sample slides", 60, due);
        task(c, "Sample call", null, due);

        JsonNode w = c.get("/api/v1/insights/workload?from=" + tomorrow + "&to=" + tomorrow.plusDays(1)).json();
        JsonNode day = w.get("days").get(0);
        assertThat(day.get("tasksDue").asInt()).isEqualTo(3);
        assertThat(day.get("estimatedTaskMinutes").asInt()).isEqualTo(180);
        assertThat(day.get("unestimatedTasks").asInt()).isEqualTo(1);
        assertThat(day.get("eventMinutes").asInt()).isEqualTo(720);
        assertThat(day.get("freeMinutes").asInt()).isEqualTo(60);
        assertThat(day.get("overloaded").asBoolean()).isTrue();
        assertThat(w.get("days").get(1).get("overloaded").asBoolean()).isFalse();
        assertThat(w.get("note").asString()).contains("1 day looks overloaded").contains("1 task has no time estimate");

        assertThat(c.get("/api/v1/insights/workload?from=" + tomorrow + "&to=" + tomorrow.plusDays(40)).status()).isEqualTo(400);
        assertThat(c.get("/api/v1/insights/workload?from=" + tomorrow + "&to=" + tomorrow.minusDays(1)).status()).isEqualTo(400);

        String t = task(c, "Sample done task", 10, null);
        assertThat(c.post("/api/v1/tasks/" + t + "/complete", "").status()).isEqualTo(200);
        JsonNode p = c.get("/api/v1/insights/patterns").json();
        assertThat(p.get("completedLast90Days").asInt()).isEqualTo(1);
        assertThat(p.get("busiestWeekday").isNull()).isTrue();
        assertThat(p.get("note").asString()).contains("at least 10");
    }

    @Test
    void predictiveAndWellnessAgentsAnswerWithReadOnlyTools() {
        ApiClient c = user();
        LocalDate firstOfLastMonth = LocalDate.now(IST).withDayOfMonth(1).minusMonths(1);
        expense(c, firstOfLastMonth.plusDays(3), 300000, "Dining", "Sample dinners");
        FakeAiServer ai = FakeAiServer.get();
        ai.plans.add(JSON.writeValueAsString(Map.of("steps", List.of(
                Map.of("tool", "insights.whatIf", "args", Map.of("category", "dining", "changePercent", -50), "why", "t"),
                Map.of("tool", "wellness.workload", "args", Map.of(), "why", "t"),
                Map.of("tool", "wellness.workload", "args", Map.of(), "why", "repeated by the model: dropped")))));
        var res = c.post("/api/v1/agents/runs", "{\"goal\":\"What if I halve my dining spend, and how busy is my week?\"}");
        assertThat(res.status()).isEqualTo(200);
        List<JsonNode> steps = new ArrayList<>();
        String event = null;
        for (String line : res.body().split("\n")) {
            if (line.startsWith("event:")) event = line.substring(6).strip();
            else if (line.startsWith("data:") && "step".equals(event)) steps.add(JSON.readTree(line.substring(5)));
        }
        assertThat(steps).hasSize(2);
        assertThat(steps.get(0).get("agent").asString()).isEqualTo("predictive");
        assertThat(steps.get(0).get("status").asString()).isEqualTo("DONE");
        assertThat(steps.get(0).get("result").asString()).contains("₹3,000 a month on Dining").contains("averaged over 1 complete month").contains("save about ₹1,500 a month (₹18,000 a year)");
        assertThat(steps.get(1).get("agent").asString()).isEqualTo("wellness");
        assertThat(steps.get(1).get("result").asString()).startsWith("Workload");

        JsonNode agents = c.get("/api/v1/agents").json();
        for (JsonNode a : agents) {
            if (List.of("predictive", "wellness").contains(a.get("key").asString())) assertThat(a.get("live").asBoolean()).isTrue();
        }
    }

    @Test
    void validationIsolationAndAccountDeletion() {
        ApiClient c = user();
        assertThat(c.post("/api/v1/insights/task-suggestion", "{\"title\":\"  \"}").status()).isEqualTo(400);
        assertThat(c.post("/api/v1/insights/task-suggestion", JSON.writeValueAsString(Map.of("title", "x".repeat(201)))).status()).isEqualTo(400);
        assertThat(newClient().get("/api/v1/insights/overview").status()).isEqualTo(401);
        assertThat(c.post("/api/v1/insights/anomalies/" + java.util.UUID.randomUUID() + "/dismiss", "").status()).isEqualTo(404);

        String tx = expense(c, LocalDate.now(IST), 1000, "Dining", "Sample");
        assertThat(c.post("/api/v1/insights/anomalies/" + tx + "/dismiss", "").status()).isEqualTo(204);
        JsonNode overview = c.get("/api/v1/insights/overview").json();
        assertThat(overview.get("mlEnabled").asBoolean()).isTrue();
        assertThat(overview.get("models")).hasSize(4);
        String userId = c.get("/api/v1/me").json().get("id").asString();
        assertThat(jdbc.queryForObject("select count(*) from model_evaluation where user_id = ?::uuid", Integer.class, userId)).isPositive();

        // Another user's data never reaches this user's requests to the ML service.
        ml.calls.clear();
        ApiClient other = user();
        other.get("/api/v1/insights/anomalies");
        assertThat(ml.calls("/v1/detect/spending-anomalies").getFirst().body().get("transactions")).isEmpty();

        assertThat(c.delete("/api/v1/me").status()).isEqualTo(204);
        assertThat(jdbc.queryForObject("select count(*) from model_evaluation where user_id = ?::uuid", Integer.class, userId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from insight_dismissal where user_id = ?::uuid", Integer.class, userId)).isZero();
    }

    @Test
    void anythingThatIsNotAModelResultIsTreatedAsUnavailableAndNothingIsLabelledMlWithoutAModel() {
        ApiClient c = user();
        LocalDate today = LocalDate.now(IST);
        for (int i = 1; i <= 5; i++) expense(c, today.minusDays(i * 5L), 40000, "Dining", "Sample meal " + i);
        String big = expense(c, today.minusDays(1), 200000, "Dining", "Sample feast");

        // A 200 with an empty body, an HTML page or JSON that isn't a result: rules, never a 500.
        for (String body : new String[] {"", "<html>proxy</html>", "{\"ok\":true}"}) {
            ml.replies.put("/v1/detect/spending-anomalies", b -> body);
            ml.replies.put("/v1/forecast/spending", b -> body);
            var a = c.get("/api/v1/insights/anomalies");
            assertThat(a.status()).as(body).isEqualTo(200);
            assertThat(a.json().get("method").asString()).isEqualTo("RULES");
            assertThat(c.get("/api/v1/insights/forecast").json().get("method").asString()).isEqualTo("RULES");
        }
        ml.replies.clear();

        // Not enough data for a model: the labelled rule runs, and says why.
        JsonNode report = c.get("/api/v1/insights/anomalies").json();
        assertThat(report.get("method").asString()).isEqualTo("RULES");
        assertThat(report.get("note").asString()).startsWith("Needs at least 20 expenses.").contains("simple rule");
        assertThat(report.get("items")).extracting(n -> n.get("transactionId").asString()).containsExactly(big);

        // The service's own run-rate fallback is a rule too.
        JsonNode f = c.get("/api/v1/insights/forecast").json();
        assertThat(f.get("method").asString()).isEqualTo("RULES");
        assertThat(f.get("approach").asString()).isEqualTo("RUN_RATE");

        // An unknown status is not stored (it would break the check constraint) and does not fail the request.
        ml.replies.put("/v1/forecast/spending", b -> "{\"model\":\"spending-forecast\",\"version\":\"%s\",\"method\":\"SOMETHING_NEW\",\"month\":\"2026-12\"}".formatted("v".repeat(40)));
        assertThat(c.get("/api/v1/insights/forecast").status()).isEqualTo(200);
    }

    @Test
    void overlappingEventsCountOnceAndOutOfRangeDatesAreRejected() {
        ApiClient c = user();
        LocalDate day = LocalDate.now(IST).plusDays(2);
        Instant nine = day.atTime(9, 0).atZone(IST).toInstant();
        for (String t : new String[] {"Sample workshop A", "Sample workshop B"}) {
            assertThat(c.post("/api/v1/calendar/events", JSON.writeValueAsString(Map.of("title", t,
                    "startsAt", nine.toString(), "endsAt", nine.plus(8, ChronoUnit.HOURS).toString()))).status()).isEqualTo(201);
        }
        JsonNode d = c.get("/api/v1/insights/workload?from=" + day + "&to=" + day).json().get("days").get(0);
        assertThat(d.get("eventMinutes").asInt()).isEqualTo(480);
        assertThat(d.get("overloaded").asBoolean()).isFalse();
        assertThat(c.get("/api/v1/insights/workload?from=+999999999-12-31").status()).isEqualTo(400);
        assertThat(c.get("/api/v1/insights/workload?from=1990-01-01&to=1990-01-02").status()).isEqualTo(400);
    }

    private static JsonNode find(JsonNode models, String name) {
        for (JsonNode m : models) if (m.get("model").asString().equals(name)) return m;
        throw new AssertionError("no model " + name);
    }
}
