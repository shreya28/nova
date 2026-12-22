package app.nova.pipelines;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import app.nova.pipelines.application.PipelineService;
import app.nova.shared.events.EventEnvelope;
import app.nova.support.ApiClient;
import app.nova.support.IntegrationTest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The document → bill pipeline end to end: Kafka trigger, lineage, quarantine, replay, duplicates and isolation. */
class PipelinesIntegrationTest extends IntegrationTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired PipelineService pipeline;
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired JsonMapper json;

    private static final LocalDate DUE = LocalDate.now().plusDays(20);

    private static byte[] bill(String provider, String consumerNo, String period, String amount, LocalDate due) {
        return """
                %s
                Electricity Bill
                Consumer No: %s
                Billing Period: %s
                Units consumed: 212
                Amount Due: Rs. %s
                Due Date: %02d/%02d/%d
                """.formatted(provider, consumerNo, period, amount, due.getDayOfMonth(), due.getMonthValue(), due.getYear()).getBytes(StandardCharsets.UTF_8);
    }

    private String upload(ApiClient c, String name, byte[] content) {
        var up = c.upload("/api/v1/documents", name, "text/plain", content);
        assertThat(up.status()).as(up.body()).isEqualTo(201);
        return up.json().get("document").get("id").asString();
    }

    private JsonNode runsFor(ApiClient c, String docId) {
        return c.get("/api/v1/pipelines/runs?documentId=" + docId).json();
    }

    private JsonNode awaitRun(ApiClient c, String docId, String outcome) {
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
            List<String> outcomes = new ArrayList<>();
            for (var r : runsFor(c, docId)) outcomes.add(r.get("outcome").asString());
            assertThat(outcomes).contains(outcome);
        });
        for (var r : runsFor(c, docId)) if (r.get("outcome").asString().equals(outcome)) return r;
        throw new AssertionError();
    }

    private static List<String> steps(JsonNode run) {
        List<String> out = new ArrayList<>();
        for (var s : run.get("steps")) out.add(s.get("step").asString() + ":" + s.get("status").asString());
        return out;
    }

    @Test
    void uploadedBillBecomesABillWithFullLineage() {
        ApiClient c = registeredClient();
        String docId = upload(c, "power.txt", bill("City Power Distribution Ltd", "0001 2345", "01/11/2026 to 30/11/2026", "1,840.50", DUE));

        JsonNode run = awaitRun(c, docId, "BILL_CREATED");
        assertThat(run.get("trigger").asString()).isEqualTo("EVENT");
        assertThat(run.get("documentName").asString()).isEqualTo("power.txt");
        assertThat(steps(run)).containsExactly("CLASSIFY:OK", "EXTRACT:OK", "VALIDATE:OK", "DEDUPE:OK", "PERSIST:OK");
        // Step details name what was found, never the values.
        for (var s : run.get("steps")) assertThat(s.get("detail").asString()).doesNotContain("1,840", "1840", "2345", "City Power");
        String billRef = run.get("outputRef").asString();
        assertThat(billRef).startsWith("bill:");
        String billId = billRef.substring(5);

        var bills = c.get("/api/v1/finance/bills").json();
        assertThat(bills.size()).isEqualTo(1);
        assertThat(bills.get(0).get("amountMinor").asLong()).isEqualTo(184050);
        assertThat(bills.get(0).get("provider").asString()).isEqualTo("City Power Distribution Ltd");

        // Lineage query: from the bill back to the document and every step that produced it.
        var lineage = c.get("/api/v1/pipelines/lineage/bills/" + billId).json();
        assertThat(lineage.get("bill").get("billingPeriod").asString()).isEqualTo("2026-11");
        assertThat(lineage.get("sourceDocumentId").asString()).isEqualTo(docId);
        assertThat(lineage.get("document").get("filename").asString()).isEqualTo("power.txt");
        assertThat(lineage.get("runs").size()).isEqualTo(1);
        assertThat(lineage.get("runs").get(0).get("steps").get(4).get("outputRef").asString()).isEqualTo(billRef);

        // Monitoring sees the run.
        var overview = c.get("/api/v1/pipelines/overview").json();
        assertThat(overview.get("byOutcome").get("BILL_CREATED").asLong()).isEqualTo(1);
        assertThat(overview.get("averageMs").isNull()).isFalse();
        assertThat(overview.get("openIssues").asLong()).isZero();
    }

    @Test
    void replayNeverCreatesASecondBill() {
        ApiClient c = registeredClient();
        String docId = upload(c, "water.txt", bill("Sample Water Board", "WB-1001", "December 2026", "420", DUE));
        awaitRun(c, docId, "BILL_CREATED");

        for (int i = 0; i < 3; i++) {
            var r = c.post("/api/v1/pipelines/documents/" + docId + "/replay", null);
            assertThat(r.status()).as(r.body()).isEqualTo(200);
            assertThat(r.json().get("outcome").asString()).isEqualTo("DUPLICATE");
            assertThat(r.json().get("trigger").asString()).isEqualTo("REPLAY");
            assertThat(steps(r.json())).containsExactly("CLASSIFY:OK", "DEDUPE:SKIPPED");
        }
        assertThat(c.get("/api/v1/finance/bills").json().size()).isEqualTo(1);

        // The same bill uploaded as a different file (same provider, account and period) is also caught.
        String copy = upload(c, "water-copy.txt", bill("Sample Water Board", "WB-1001", "December 2026", "420", DUE.plusDays(1)));
        JsonNode dup = awaitRun(c, copy, "DUPLICATE");
        assertThat(dup.get("detail").asString()).contains("same provider, account and billing period");
        assertThat(c.get("/api/v1/finance/bills").json().size()).isEqualTo(1);
    }

    @Test
    void invalidBillsAreQuarantinedForReviewNotDropped() {
        ApiClient c = registeredClient();
        String docId = upload(c, "odd-bill.txt", """
                Sample Gas Agency
                Bill
                Consumer No: GAS-552
                Amount Due: Rs. 0.00
                """.getBytes(StandardCharsets.UTF_8));
        JsonNode run = awaitRun(c, docId, "NEEDS_REVIEW");
        assertThat(steps(run)).containsExactly("CLASSIFY:OK", "EXTRACT:OK", "VALIDATE:QUARANTINED");
        assertThat(c.get("/api/v1/finance/bills").json().size()).isZero();

        var issues = c.get("/api/v1/pipelines/issues").json();
        assertThat(issues.size()).isEqualTo(1);
        var issue = issues.get(0);
        assertThat(issue.get("documentName").asString()).isEqualTo("odd-bill.txt");
        List<String> codes = new ArrayList<>();
        for (var r : issue.get("reasons")) codes.add(r.get("code").asString());
        assertThat(codes).containsExactlyInAnyOrder("INVALID_AMOUNT", "MISSING_DUE_DATE");
        assertThat(issue.get("extracted").get("provider").asString()).isEqualTo("Sample Gas Agency");
        String issueId = issue.get("id").asString();

        // A replay updates the same review item instead of adding another.
        assertThat(c.post("/api/v1/pipelines/documents/" + docId + "/replay", null).json().get("outcome").asString()).isEqualTo("NEEDS_REVIEW");
        assertThat(c.get("/api/v1/pipelines/issues").json().size()).isEqualTo(1);

        // Corrections go through the same checks.
        assertThat(c.post("/api/v1/pipelines/issues/" + issueId + "/resolve", """
                {"provider":"Sample Gas Agency","amountMinor":82000,"dueOn":"2035-01-01"}""").status()).isEqualTo(400);
        assertThat(c.post("/api/v1/pipelines/issues/" + issueId + "/resolve", """
                {"provider":"","amountMinor":82000,"dueOn":"%s"}""".formatted(DUE)).status()).isEqualTo(400);
        var resolved = c.post("/api/v1/pipelines/issues/" + issueId + "/resolve", """
                {"provider":"Sample Gas Agency","amountMinor":82000,"dueOn":"%s","accountRef":"GAS-552"}""".formatted(DUE));
        assertThat(resolved.status()).as(resolved.body()).isEqualTo(201);
        assertThat(resolved.json().get("sourceDocumentId").asString()).isEqualTo(docId);
        var lastRun = resolved.json().get("runs").get(0);
        assertThat(lastRun.get("trigger").asString()).isEqualTo("REVIEW");
        assertThat(steps(lastRun)).containsExactly("REVIEW:OK", "PERSIST:OK");
        assertThat(c.get("/api/v1/finance/bills").json().size()).isEqualTo(1);
        assertThat(c.get("/api/v1/pipelines/issues").json().size()).isZero();
        assertThat(c.get("/api/v1/pipelines/issues?status=RESOLVED").json().size()).isEqualTo(1);
        assertThat(c.post("/api/v1/pipelines/issues/" + issueId + "/resolve", """
                {"provider":"Sample Gas Agency","amountMinor":82000,"dueOn":"%s"}""".formatted(DUE)).status()).isEqualTo(409);
        assertThat(c.post("/api/v1/pipelines/documents/" + docId + "/replay", null).json().get("outcome").asString()).isEqualTo("DUPLICATE");
    }

    @Test
    void scannedBillsAndNonBillsAreHandledAndReclassifyingTriggersThePipeline() {
        ApiClient c = registeredClient();
        String notes = upload(c, "notes.txt", "Shopping list: rice, dal, curd\nCall the plumber on Monday".getBytes(StandardCharsets.UTF_8));
        JsonNode skipped = awaitRun(c, notes, "SKIPPED");
        assertThat(steps(skipped)).containsExactly("CLASSIFY:SKIPPED");

        // The user marks a text without bill keywords as a bill: the pipeline runs again and asks for review.
        assertThat(c.patch("/api/v1/documents/" + notes, "{\"documentType\":\"BILL\"}").status()).isEqualTo(200);
        awaitRun(c, notes, "NEEDS_REVIEW");
        String issueId = c.get("/api/v1/pipelines/issues").json().get(0).get("id").asString();
        assertThat(c.post("/api/v1/pipelines/issues/" + issueId + "/dismiss", null).status()).isEqualTo(204);
        assertThat(c.post("/api/v1/pipelines/issues/" + issueId + "/dismiss", null).status()).isEqualTo(409);
        assertThat(c.get("/api/v1/pipelines/issues?status=DISMISSED").json().size()).isEqualTo(1);
        assertThat(c.get("/api/v1/pipelines/issues?status=WHATEVER").status()).isEqualTo(400);
    }

    @Test
    void duplicateEventDeliveryIsProcessedOnce() throws Exception {
        ApiClient c = registeredClient();
        String docId = upload(c, "power.txt", bill("Sample Power Co", "SP-9", "December 2026", "999", DUE));
        awaitRun(c, docId, "BILL_CREATED");
        UUID user = UUID.fromString(c.get("/api/v1/me").json().get("id").asString());

        // The same event sent twice straight to Kafka: one run, then nothing.
        var event = new EventEnvelope(UUID.randomUUID(), "document.reclassified", user, "document", UUID.fromString(docId), Instant.now(), Map.of());
        String msg = json.writeValueAsString(event);
        kafka.send("nova.events.v1", user.toString(), msg).get();
        kafka.send("nova.events.v1", user.toString(), msg).get();
        // A sentinel event on the same key (same partition, so handled after both copies): once it has run, both copies have been seen.
        var sentinel = new EventEnvelope(UUID.randomUUID(), "document.reclassified", user, "document", UUID.fromString(docId), Instant.now(), Map.of());
        kafka.send("nova.events.v1", user.toString(), json.writeValueAsString(sentinel)).get();
        await().atMost(Duration.ofSeconds(60)).until(() -> jdbc.queryForObject("select count(*) from pipeline_run where event_id = ?", Long.class, sentinel.id()) == 1);
        // Upload run + one run for the duplicated event + the sentinel's run.
        assertThat(runsFor(c, docId).size()).isEqualTo(3);
        // A direct second call with the same event id is ignored as well.
        assertThat(pipeline.run(user, UUID.fromString(docId), PipelineService.Trigger.EVENT, event.id())).isNull();
        // Events for a deleted account are skipped rather than failing.
        assertThat(pipeline.run(UUID.randomUUID(), UUID.fromString(docId), PipelineService.Trigger.EVENT, UUID.randomUUID())).isNull();
    }

    @Test
    void oneUserCannotSeeOrTouchAnothersPipeline() {
        ApiClient a = registeredClient();
        ApiClient b = registeredClient();
        String docId = upload(a, "power.txt", bill("Sample Power Co", "SP-10", "December 2026", "999", DUE));
        String billId = awaitRun(a, docId, "BILL_CREATED").get("outputRef").asString().substring(5);
        String odd = upload(a, "odd.txt", "Sample Gas Agency\nBill\nAmount Due: Rs. 0".getBytes(StandardCharsets.UTF_8));
        awaitRun(a, odd, "NEEDS_REVIEW");
        String issueId = a.get("/api/v1/pipelines/issues").json().get(0).get("id").asString();

        assertThat(b.get("/api/v1/pipelines/runs?documentId=" + docId).json().size()).isZero();
        assertThat(b.get("/api/v1/pipelines/overview").json().get("runs").asLong()).isZero();
        assertThat(b.get("/api/v1/pipelines/issues").json().size()).isZero();
        assertThat(b.get("/api/v1/pipelines/lineage/bills/" + billId).status()).isEqualTo(404);
        assertThat(b.post("/api/v1/pipelines/documents/" + docId + "/replay", null).status()).isEqualTo(404);
        assertThat(b.post("/api/v1/pipelines/issues/" + issueId + "/dismiss", null).status()).isEqualTo(404);
        assertThat(b.post("/api/v1/pipelines/issues/" + issueId + "/resolve", """
                {"provider":"X","amountMinor":100,"dueOn":"%s"}""".formatted(DUE)).status()).isEqualTo(404);
        assertThat(newClient().get("/api/v1/pipelines/overview").status()).isEqualTo(401);
    }
}
