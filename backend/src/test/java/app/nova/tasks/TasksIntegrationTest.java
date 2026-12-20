package app.nova.tasks;

import static org.assertj.core.api.Assertions.assertThat;

import app.nova.support.ApiClient;
import app.nova.support.IntegrationTest;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TasksIntegrationTest extends IntegrationTest {

    private String create(ApiClient c, String json) {
        var r = c.post("/api/v1/tasks", json);
        assertThat(r.status()).as(r.body()).isEqualTo(201);
        return r.json().get("id").asString();
    }

    @Test
    void createListUpdateCompleteDelete() {
        ApiClient c = registeredClient();
        String id = create(c, """
                {"title":"  Renew passport  ","priority":1,"dueAt":"2027-01-10T04:30:00Z","estimatedMinutes":45}""");

        var got = c.get("/api/v1/tasks/" + id);
        assertThat(got.status()).isEqualTo(200);
        assertThat(got.json().get("title").asString()).isEqualTo("Renew passport");
        assertThat(got.json().get("status").asString()).isEqualTo("TODO");
        assertThat(got.header("ETag")).isEqualTo("\"0\"");

        var list = c.get("/api/v1/tasks");
        assertThat(list.json().get("totalItems").asLong()).isEqualTo(1);

        var patched = c.patch("/api/v1/tasks/" + id, """
                {"title":"Renew passport (Tatkal)","clearEstimate":true}""", Map.of("If-Match", "\"0\""));
        assertThat(patched.status()).as(patched.body()).isEqualTo(200);
        assertThat(patched.json().get("estimatedMinutes").isNull()).isTrue();
        assertThat(patched.header("ETag")).isEqualTo("\"1\"");

        var stale = c.patch("/api/v1/tasks/" + id, """
                {"title":"Stale write"}""", Map.of("If-Match", "\"0\""));
        assertThat(stale.status()).isEqualTo(412);

        var done = c.post("/api/v1/tasks/" + id + "/complete", null);
        assertThat(done.json().get("status").asString()).isEqualTo("DONE");
        assertThat(done.json().get("completedAt").isNull()).isFalse();

        var reopened = c.post("/api/v1/tasks/" + id + "/reopen", null);
        assertThat(reopened.json().get("status").asString()).isEqualTo("TODO");
        assertThat(reopened.json().get("completedAt").isNull()).isTrue();

        assertThat(c.delete("/api/v1/tasks/" + id).status()).isEqualTo(204);
        assertThat(c.get("/api/v1/tasks/" + id).status()).isEqualTo(404);
    }

    @Test
    void dependenciesBlockCompletionAndRejectCycles() {
        ApiClient c = registeredClient();
        String a = create(c, "{\"title\":\"Collect documents\"}");
        String b = create(c, "{\"title\":\"Submit application\"}");
        assertThat(c.post("/api/v1/tasks/" + b + "/dependencies", "{\"dependsOnTaskId\":\"" + a + "\"}").status()).isEqualTo(204);

        var blocked = c.post("/api/v1/tasks/" + b + "/complete", null);
        assertThat(blocked.status()).isEqualTo(409);
        assertThat(blocked.json().get("detail").asString()).contains("depends on");

        var cycle = c.post("/api/v1/tasks/" + a + "/dependencies", "{\"dependsOnTaskId\":\"" + b + "\"}");
        assertThat(cycle.status()).isEqualTo(409);
        assertThat(cycle.json().get("detail").asString()).contains("circular");

        assertThat(c.post("/api/v1/tasks/" + a + "/complete", null).status()).isEqualTo(200);
        assertThat(c.post("/api/v1/tasks/" + b + "/complete", null).status()).isEqualTo(200);
        assertThat(c.get("/api/v1/tasks/" + b).json().get("dependsOn").get(0).asString()).isEqualTo(a);
    }

    @Test
    void completingRecurringTaskCreatesNextOccurrence() {
        ApiClient c = registeredClient();
        String id = create(c, """
                {"title":"Pay rent","dueAt":"2027-01-01T04:30:00Z","recurrenceRule":"FREQ=MONTHLY"}""");
        c.post("/api/v1/tasks/" + id + "/complete", null);
        var open = c.get("/api/v1/tasks?status=TODO");
        assertThat(open.json().get("totalItems").asLong()).isEqualTo(1);
        var next = open.json().get("items").get(0);
        assertThat(next.get("title").asString()).isEqualTo("Pay rent");
        assertThat(next.get("dueAt").asString()).isEqualTo("2027-02-01T04:30:00Z");
        assertThat(next.get("recurrenceRule").asString()).isEqualTo("FREQ=MONTHLY");
    }

    @Test
    void subtasksAreOneLevelAndHiddenFromTopLevelList() {
        ApiClient c = registeredClient();
        String parent = create(c, "{\"title\":\"Plan Goa trip\"}");
        String child = create(c, "{\"title\":\"Book flights\",\"parentTaskId\":\"" + parent + "\"}");
        assertThat(c.post("/api/v1/tasks", "{\"title\":\"Too deep\",\"parentTaskId\":\"" + child + "\"}").status()).isEqualTo(400);
        assertThat(c.get("/api/v1/tasks").json().get("totalItems").asLong()).isEqualTo(1);
        assertThat(c.get("/api/v1/tasks/" + parent + "/subtasks").json().size()).isEqualTo(1);
    }

    @Test
    void invalidInputIsRejected() {
        ApiClient c = registeredClient();
        assertThat(c.post("/api/v1/tasks", "{\"title\":\"\"}").status()).isEqualTo(400);
        assertThat(c.post("/api/v1/tasks", "{\"title\":\"x\",\"priority\":9}").status()).isEqualTo(400);
        assertThat(c.post("/api/v1/tasks", "{\"title\":\"x\",\"recurrenceRule\":\"FREQ=HOURLY\"}").status()).isEqualTo(400);
    }

    @Test
    void parseTurnsTextIntoDraftWithoutSaving() {
        ApiClient c = registeredClient();
        var r = c.post("/api/v1/tasks/parse", "{\"text\":\"Call the bank tomorrow 4pm !high ~30m\"}");
        assertThat(r.status()).as(r.body()).isEqualTo(200);
        assertThat(r.json().get("title").asString()).isEqualTo("Call the bank");
        assertThat(r.json().get("priority").asInt()).isEqualTo(1);
        assertThat(r.json().get("estimatedMinutes").asInt()).isEqualTo(30);
        assertThat(r.json().get("dueAt").isNull()).isFalse();
        assertThat(c.get("/api/v1/tasks").json().get("totalItems").asLong()).isZero();
    }
}
