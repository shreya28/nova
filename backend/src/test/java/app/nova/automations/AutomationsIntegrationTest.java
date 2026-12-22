package app.nova.automations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import app.nova.automations.application.AutomationEngine;
import app.nova.support.ApiClient;
import app.nova.support.IntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/** Phase 9: automations (trigger, approval, pause/resume, schedule), notifications, briefings and scheduling suggestions. */
class AutomationsIntegrationTest extends IntegrationTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired AutomationEngine engine;
    @Autowired JdbcTemplate jdbc;

    private ApiClient user() {
        ApiClient c = registeredClient();
        assertThat(c.patch("/api/v1/me", "{\"timezone\":\"Asia/Kolkata\"}").status()).isEqualTo(200);
        return c;
    }

    private String create(ApiClient c, String body) {
        var r = c.post("/api/v1/automations", body);
        assertThat(r.status()).as(r.body()).isEqualTo(201);
        return r.json().get("id").asString();
    }

    private List<String> statuses(ApiClient c, String automationId) {
        List<String> out = new ArrayList<>();
        for (var e : c.get("/api/v1/automations/" + automationId + "/executions").json()) out.add(e.get("status").asString());
        return out;
    }

    private List<String> taskTitles(ApiClient c) {
        List<String> out = new ArrayList<>();
        for (var t : c.get("/api/v1/tasks?size=100").json().get("items")) out.add(t.get("title").asString());
        return out;
    }

    private static final String BILL_REMINDER = """
            {"name":"Bill reminder","triggerType":"EVENT","triggerEvent":"finance.bill_created",
             "conditions":[{"field":"amount","op":"gte","value":500}],
             "actionType":"CREATE_TASK","actionParams":{"title":"Pay {provider} bill ({amount})","dueOffsetDays":-3,"priority":1}}""";

    @Test
    void eventTriggerRunsWhenConditionsMatchAndSkipsOtherwise() {
        ApiClient c = user();
        String id = create(c, BILL_REMINDER);
        LocalDate due = LocalDate.now(IST).plusDays(10);

        c.post("/api/v1/finance/bills", """
                {"provider":"City Power","amountMinor":184000,"dueOn":"%s"}""".formatted(due));
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(statuses(c, id)).containsExactly("SUCCEEDED"));
        JsonNode task = c.get("/api/v1/tasks?size=100").json().get("items").get(0);
        assertThat(task.get("title").asString()).isEqualTo("Pay City Power bill (₹1,840)");
        assertThat(task.get("priority").asInt()).isEqualTo(1);
        assertThat(Instant.parse(task.get("dueAt").asString())).isEqualTo(due.minusDays(3).atTime(9, 0).atZone(IST).toInstant());
        JsonNode exec = c.get("/api/v1/automations/" + id + "/executions").json().get(0);
        assertThat(exec.get("outputRef").asString()).isEqualTo("task:" + task.get("id").asString());
        assertThat(exec.get("detail").asString()).contains("create the task");

        // Below the amount condition: recorded as skipped, nothing created.
        c.post("/api/v1/finance/bills", """
                {"provider":"Water Board","amountMinor":12000,"dueOn":"%s"}""".formatted(due));
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(statuses(c, id)).containsExactly("SKIPPED", "SUCCEEDED"));
        assertThat(taskTitles(c)).hasSize(1);
        assertThat(c.get("/api/v1/automations").json().get(0).get("lastRunAt").isNull()).isFalse();
    }

    @Test
    void askModeHoldsEveryActionForApproval() {
        ApiClient c = user();
        String id = create(c, """
                {"name":"Ask before noting new tasks","triggerType":"EVENT","triggerEvent":"task.created","approvalMode":"ASK",
                 "actionType":"NOTIFY","actionParams":{"title":"New task: {title}","body":"Priority {priority}"}}""");
        c.post("/api/v1/tasks", "{\"title\":\"Renew passport\",\"priority\":2}");
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(statuses(c, id)).containsExactly("AWAITING_APPROVAL"));

        JsonNode pending = c.get("/api/v1/automations/executions?status=AWAITING_APPROVAL").json();
        assertThat(pending).hasSize(1);
        assertThat(pending.get(0).get("planned").get("title").asString()).isEqualTo("New task: Renew passport");
        // Only the request for approval is in the inbox; the action itself hasn't happened.
        JsonNode inbox = c.get("/api/v1/notifications").json();
        assertThat(inbox.get("items")).hasSize(1);
        assertThat(inbox.get("items").get(0).get("title").asString()).isEqualTo("Approve: notify you: “New task: Renew passport”");
        assertThat(inbox.get("items").get(0).get("link").asString()).isEqualTo("/automations");

        String execId = pending.get(0).get("id").asString();
        var ok = c.post("/api/v1/automations/executions/" + execId + "/approve", null);
        assertThat(ok.status()).as(ok.body()).isEqualTo(200);
        assertThat(ok.json().get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(c.get("/api/v1/notifications").json().get("items").get(0).get("title").asString()).isEqualTo("New task: Renew passport");
        assertThat(c.post("/api/v1/automations/executions/" + execId + "/approve", null).status()).isEqualTo(409);

        c.post("/api/v1/tasks", "{\"title\":\"Book dentist\"}");
        await().atMost(Duration.ofSeconds(60)).until(() -> c.get("/api/v1/automations/executions?status=AWAITING_APPROVAL").json().size() == 1);
        String second = c.get("/api/v1/automations/executions?status=AWAITING_APPROVAL").json().get(0).get("id").asString();
        assertThat(c.post("/api/v1/automations/executions/" + second + "/reject", null).json().get("status").asString()).isEqualTo("REJECTED");
        assertThat(c.get("/api/v1/notifications").json().get("items").size()).isEqualTo(3); // 2 approval requests + 1 approved notification
    }

    @Test
    void pausedAutomationsIgnoreTriggersAndResumeCleanly() {
        ApiClient c = user();
        String paused = create(c, """
                {"name":"Note bills","triggerType":"EVENT","triggerEvent":"finance.bill_created","actionType":"NOTIFY","actionParams":{"title":"Bill from {provider}"}}""");
        String sentinel = create(c, """
                {"name":"Sentinel","triggerType":"EVENT","triggerEvent":"finance.bill_created","actionType":"NOTIFY","actionParams":{"title":"Sentinel {provider}"}}""");
        var p = c.post("/api/v1/automations/" + paused + "/pause", null);
        assertThat(p.json().get("status").asString()).isEqualTo("PAUSED");
        assertThat(c.post("/api/v1/automations/" + paused + "/pause", null).json().get("status").asString()).isEqualTo("PAUSED");
        LocalDate due = LocalDate.now(IST).plusDays(5);

        c.post("/api/v1/finance/bills", "{\"provider\":\"Gas Co\",\"amountMinor\":50000,\"dueOn\":\"%s\"}".formatted(due));
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(statuses(c, sentinel)).hasSize(1));
        assertThat(statuses(c, paused)).isEmpty();

        assertThat(c.post("/api/v1/automations/" + paused + "/resume", null).json().get("status").asString()).isEqualTo("ACTIVE");
        c.post("/api/v1/finance/bills", "{\"provider\":\"Net Co\",\"amountMinor\":70000,\"dueOn\":\"%s\"}".formatted(due));
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(statuses(c, paused)).containsExactly("SUCCEEDED"));
        // The bill created while paused was not replayed on resume.
        List<String> titles = new ArrayList<>();
        for (var n : c.get("/api/v1/notifications").json().get("items")) titles.add(n.get("title").asString());
        assertThat(titles).contains("Bill from Net Co").doesNotContain("Bill from Gas Co");

        // A paused daily automation has no next run and the scheduler leaves it alone.
        String daily = create(c, "{\"name\":\"Daily note\",\"triggerType\":\"SCHEDULE\",\"scheduleTime\":\"07:30\",\"actionType\":\"NOTIFY\",\"actionParams\":{\"title\":\"Good morning, it is {weekday}\"}}");
        assertThat(c.post("/api/v1/automations/" + daily + "/pause", null).json().get("nextRunAt").isNull()).isTrue();
        jdbc.update("update automation set next_run_at = now() - interval '1 minute' where id = ?::uuid", daily);
        engine.runDue();
        assertThat(statuses(c, daily)).isEmpty();
    }

    @Test
    void dailyBriefingRunsOncePerDayAndTellsTheUser() {
        ApiClient c = user();
        // Due at the end of today (local), whatever time the test runs.
        Instant endOfToday = LocalDate.now(IST).plusDays(1).atStartOfDay(IST).toInstant().minusSeconds(60);
        c.post("/api/v1/tasks", "{\"title\":\"Submit report\",\"dueAt\":\"%s\"}".formatted(endOfToday));
        c.post("/api/v1/finance/bills", "{\"provider\":\"City Power\",\"amountMinor\":184000,\"dueOn\":\"%s\"}".formatted(LocalDate.now(IST).plusDays(3)));
        String id = create(c, "{\"name\":\"Morning briefing\",\"triggerType\":\"SCHEDULE\",\"scheduleTime\":\"08:00\",\"actionType\":\"BRIEFING\",\"actionParams\":{}}");
        JsonNode a = c.get("/api/v1/automations/" + id).json();
        Instant next = Instant.parse(a.get("nextRunAt").asString());
        assertThat(next.atZone(IST).toLocalTime()).isEqualTo(LocalTime.of(8, 0));
        assertThat(next).isAfter(Instant.now());

        jdbc.update("update automation set next_run_at = ? where id = ?::uuid", java.sql.Timestamp.from(LocalDate.now(IST).minusDays(1).atTime(8, 0).atZone(IST).toInstant()), id);
        assertThat(engine.runDue()).isGreaterThanOrEqualTo(1);
        assertThat(statuses(c, id)).containsExactly("SUCCEEDED");
        // Forced due again for the same local day: the execution key stops a second run.
        jdbc.update("update automation set next_run_at = ? where id = ?::uuid", java.sql.Timestamp.from(LocalDate.now(IST).minusDays(1).atTime(8, 0).atZone(IST).toInstant()), id);
        engine.runDue();
        assertThat(statuses(c, id)).containsExactly("SUCCEEDED");

        JsonNode briefing = c.get("/api/v1/briefings/today").json();
        assertThat(briefing.get("tasks").get(0).get("title").asString()).isEqualTo("Submit report");
        assertThat(briefing.get("bills").get(0).get("provider").asString()).isEqualTo("City Power");
        assertThat(briefing.get("highlights").toString()).contains("bill is due in the next 7 days");
        JsonNode n = c.get("/api/v1/notifications").json().get("items").get(0);
        assertThat(n.get("title").asString()).startsWith("Your briefing for");
        assertThat(n.get("link").asString()).isEqualTo("/");
        assertThat(c.post("/api/v1/automations/" + id + "/run", null).json().get("status").asString()).isEqualTo("SUCCEEDED");
    }

    @Test
    void tasksCreatedByAutomationsDoNotTriggerThemAgain() {
        ApiClient c = user();
        String id = create(c, """
                {"name":"Follow-up","triggerType":"EVENT","triggerEvent":"task.created","actionType":"CREATE_TASK","actionParams":{"title":"Follow up: {title}"}}""");
        c.post("/api/v1/tasks", "{\"title\":\"Call the bank\"}");
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(taskTitles(c)).contains("Follow up: Call the bank"));
        // A sentinel task proves later events have been processed: its follow-up appears, and nothing follows up a follow-up.
        c.post("/api/v1/tasks", "{\"title\":\"Sentinel\"}");
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(taskTitles(c)).contains("Follow up: Sentinel"));
        assertThat(taskTitles(c)).hasSize(4).noneMatch(t -> t.startsWith("Follow up: Follow up"));
        assertThat(statuses(c, id)).hasSize(2);
    }

    @Test
    void quietHoursHoldNotificationsAndInvalidDefinitionsAreRejected() {
        ApiClient c = user();
        LocalTime now = LocalTime.now(IST);
        var s = c.put("/api/v1/notifications/settings", "{\"quietStart\":\"%s\",\"quietEnd\":\"%s\"}".formatted(
                now.minusMinutes(30).withSecond(0).withNano(0), now.plusMinutes(60).withSecond(0).withNano(0)), java.util.Map.of());
        assertThat(s.status()).as(s.body()).isEqualTo(200);
        String id = create(c, "{\"name\":\"Note\",\"triggerType\":\"SCHEDULE\",\"scheduleTime\":\"06:00\",\"actionType\":\"NOTIFY\",\"actionParams\":{\"title\":\"Hello\"}}");
        assertThat(c.post("/api/v1/automations/" + id + "/run", null).json().get("status").asString()).isEqualTo("SUCCEEDED");
        JsonNode inbox = c.get("/api/v1/notifications").json();
        assertThat(inbox.get("items")).isEmpty();
        assertThat(inbox.get("heldForQuietHours").asLong()).isEqualTo(1);
        assertThat(c.put("/api/v1/notifications/settings", "{\"quietStart\":\"22:00\"}", java.util.Map.of()).status()).isEqualTo(400);

        assertThat(c.post("/api/v1/automations", "{\"name\":\"x\",\"triggerType\":\"EVENT\",\"triggerEvent\":\"finance.bill_created\",\"actionType\":\"NOTIFY\",\"actionParams\":{\"title\":\"{secret}\"}}").status()).isEqualTo(400);
        assertThat(c.post("/api/v1/automations", "{\"name\":\"x\",\"triggerType\":\"EVENT\",\"triggerEvent\":\"task.created\",\"actionType\":\"BRIEFING\",\"actionParams\":{}}").status()).isEqualTo(400);
        assertThat(c.post("/api/v1/automations", "{\"name\":\"\",\"triggerType\":\"SCHEDULE\",\"scheduleTime\":\"06:00\",\"actionType\":\"BRIEFING\"}").status()).isEqualTo(400);
        String evt = create(c, BILL_REMINDER);
        assertThat(c.post("/api/v1/automations/" + evt + "/run", null).status()).isEqualTo(400);
    }

    @Test
    void schedulingSuggestionsUseFreeTimeAndAcceptingBooksABlock() {
        ApiClient c = user();
        String taskId = c.post("/api/v1/tasks", "{\"title\":\"Draft budget\",\"estimatedMinutes\":60}").json().get("id").asString();
        JsonNode s = c.get("/api/v1/insights/schedule-suggestions").json();
        assertThat(s.get("items")).isNotEmpty();
        JsonNode first = s.get("items").get(0);
        assertThat(first.get("taskId").asString()).isEqualTo(taskId);
        assertThat(first.get("minutes").asInt()).isEqualTo(60);
        Instant start = Instant.parse(first.get("start").asString());
        LocalTime local = start.atZone(IST).toLocalTime();
        assertThat(local).isBetween(LocalTime.of(9, 0), LocalTime.of(18, 0));
        assertThat(first.get("reason").asString()).contains("60 min (your estimate)");

        String body = "{\"taskId\":\"%s\",\"start\":\"%s\",\"end\":\"%s\"}".formatted(taskId, first.get("start").asString(), first.get("end").asString());
        var ok = c.post("/api/v1/insights/schedule-suggestions/accept", body);
        assertThat(ok.status()).as(ok.body()).isEqualTo(201);
        assertThat(ok.json().get("title").asString()).isEqualTo("Focus: Draft budget");
        assertThat(c.post("/api/v1/insights/schedule-suggestions/accept", body).status()).isEqualTo(409);
        // Once booked, the task isn't suggested again.
        for (var item : c.get("/api/v1/insights/schedule-suggestions").json().get("items")) assertThat(item.get("taskId").asString()).isNotEqualTo(taskId);
        assertThat(c.get("/api/v1/insights/what-if?category=Dining&changePercent=-30").status()).isEqualTo(400);
    }

    @Test
    void oneUserCannotSeeOrControlAnothersAutomations() {
        ApiClient a = user();
        ApiClient b = user();
        String id = create(a, """
                {"name":"Ask","triggerType":"EVENT","triggerEvent":"task.created","approvalMode":"ASK","actionType":"NOTIFY","actionParams":{"title":"New: {title}"}}""");
        a.post("/api/v1/tasks", "{\"title\":\"Private task\"}");
        await().atMost(Duration.ofSeconds(60)).until(() -> a.get("/api/v1/automations/executions?status=AWAITING_APPROVAL").json().size() == 1);
        String exec = a.get("/api/v1/automations/executions?status=AWAITING_APPROVAL").json().get(0).get("id").asString();

        assertThat(b.get("/api/v1/automations").json()).isEmpty();
        assertThat(b.get("/api/v1/automations/" + id).status()).isEqualTo(404);
        assertThat(b.post("/api/v1/automations/" + id + "/pause", null).status()).isEqualTo(404);
        assertThat(b.delete("/api/v1/automations/" + id).status()).isEqualTo(404);
        assertThat(b.get("/api/v1/automations/" + id + "/executions").status()).isEqualTo(404);
        assertThat(b.post("/api/v1/automations/executions/" + exec + "/approve", null).status()).isEqualTo(404);
        assertThat(b.post("/api/v1/automations/executions/" + exec + "/reject", null).status()).isEqualTo(404);
        assertThat(b.post("/api/v1/automations/" + id + "/run", null).status()).isEqualTo(404);
        assertThat(b.patch("/api/v1/automations/" + id, "{\"name\":\"x\",\"triggerType\":\"SCHEDULE\",\"scheduleTime\":\"06:00\",\"actionType\":\"BRIEFING\"}").status()).isEqualTo(404);
        String notificationId = a.get("/api/v1/notifications").json().get("items").get(0).get("id").asString();
        assertThat(b.post("/api/v1/notifications/" + notificationId + "/read", null).status()).isEqualTo(404);
        assertThat(a.get("/api/v1/notifications").json().get("unread").asLong()).isEqualTo(1);
        assertThat(b.get("/api/v1/automations/executions").json()).isEmpty();
        assertThat(b.get("/api/v1/notifications").json().get("items")).isEmpty();
        assertThat(a.delete("/api/v1/automations/" + id).status()).isEqualTo(204);
        assertThat(newClient().get("/api/v1/automations").status()).isEqualTo(401);
    }

    @Test
    void calendarAndDocumentTriggersRunAndRedeliveryIsHarmless() {
        ApiClient c = user();
        String onEvent = create(c, """
                {"name":"Prep","triggerType":"EVENT","triggerEvent":"calendar.event_created","conditions":[{"field":"title","op":"contains","value":"review"}],
                 "actionType":"CREATE_TASK","actionParams":{"title":"Prepare for {title} at {startsAt}","dueOffsetDays":-1}}""");
        String onDoc = create(c, """
                {"name":"Doc","triggerType":"EVENT","triggerEvent":"document.uploaded","actionType":"NOTIFY","actionParams":{"title":"Uploaded {filename}"}}""");
        LocalDate day = LocalDate.now(IST).plusDays(5);
        Instant start = day.atTime(15, 0).atZone(IST).toInstant();
        c.post("/api/v1/calendar/events", "{\"title\":\"Budget review\",\"startsAt\":\"%s\",\"endsAt\":\"%s\"}".formatted(start, start.plusSeconds(3600)));
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(statuses(c, onEvent)).containsExactly("SUCCEEDED"));
        assertThat(taskTitles(c)).containsExactly("Prepare for Budget review at 15:00");

        var up = c.upload("/api/v1/documents", "notes.txt", "text/plain", "Plain notes, nothing else.".getBytes());
        assertThat(up.status()).as(up.body()).isEqualTo(201);
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(statuses(c, onDoc)).containsExactly("SUCCEEDED"));

        // The same event delivered again (as Kafka may) changes nothing.
        String eventId = jdbc.queryForObject("select substring(trigger_ref from 7) from automation_execution where automation_id = ?::uuid", String.class, onEvent);
        var again = jdbc.queryForObject("select id, event_type, user_id, aggregate_type, aggregate_id, occurred_at from outbox_event where id = ?::uuid",
                (rs, n) -> new app.nova.shared.events.EventEnvelope(rs.getObject(1, java.util.UUID.class), rs.getString(2), rs.getObject(3, java.util.UUID.class),
                        rs.getString(4), rs.getObject(5, java.util.UUID.class), rs.getTimestamp(6).toInstant(), java.util.Map.of()), eventId);
        assertThat(engine.onEvent(again)).isZero();
        assertThat(statuses(c, onEvent)).hasSize(1);
        assertThat(taskTitles(c)).hasSize(1);
    }

    @Test
    void longOrEmptyFilledInTextStillFitsAndPausedAutomationsCantBeApproved() {
        ApiClient c = user();
        String follow = create(c, """
                {"name":"Follow-up","triggerType":"EVENT","triggerEvent":"task.created","approvalMode":"ASK","actionType":"CREATE_TASK","actionParams":{"title":"Follow up: {title}"}}""");
        c.post("/api/v1/tasks", "{\"title\":\"%s\"}".formatted("x".repeat(200)));
        await().atMost(Duration.ofSeconds(60)).until(() -> c.get("/api/v1/automations/executions?status=AWAITING_APPROVAL").json().size() == 1);
        JsonNode held = c.get("/api/v1/automations/executions?status=AWAITING_APPROVAL").json().get(0);
        assertThat(held.get("planned").get("title").asString()).hasSize(200).endsWith("…");

        assertThat(c.post("/api/v1/automations/" + follow + "/pause", null).status()).isEqualTo(200);
        assertThat(c.post("/api/v1/automations/executions/" + held.get("id").asString() + "/approve", null).status()).isEqualTo(409);
        c.post("/api/v1/automations/" + follow + "/resume", null);
        var ok = c.post("/api/v1/automations/executions/" + held.get("id").asString() + "/approve", null);
        assertThat(ok.status()).as(ok.body()).isEqualTo(200);
        assertThat(taskTitles(c)).anyMatch(t -> t.startsWith("Follow up: xxx") && t.length() == 200);

        String empty = create(c, "{\"name\":\"Where\",\"triggerType\":\"SCHEDULE\",\"scheduleTime\":\"06:00\",\"actionType\":\"NOTIFY\",\"actionParams\":{\"title\":\" {date} \"}}");
        assertThat(c.post("/api/v1/automations/" + empty + "/run", null).json().get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(c.post("/api/v1/automations", "{\"name\":\"x\",\"triggerType\":\"SCHEDULE\",\"scheduleTime\":\"06:00\",\"conditions\":[null],\"actionType\":\"BRIEFING\"}").status()).isEqualTo(400);
        assertThat(c.post("/api/v1/automations", "{\"name\":\"x\",\"triggerType\":\"SCHEDULE\",\"scheduleTime\":\"06:00\"}").status()).isEqualTo(400);
    }
}
