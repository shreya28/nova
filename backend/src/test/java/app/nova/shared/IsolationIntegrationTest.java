package app.nova.shared;

import static org.assertj.core.api.Assertions.assertThat;

import app.nova.support.ApiClient;
import app.nova.support.IntegrationTest;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** One user can never read, change or even detect another user's data: every probe answers 404 or an empty list. */
class IsolationIntegrationTest extends IntegrationTest {

    @Test
    void usersCannotSeeOrTouchEachOthersData() {
        ApiClient alice = registeredClient();
        ApiClient bob = registeredClient();

        String task = alice.post("/api/v1/tasks", "{\"title\":\"Alice private task\"}").json().get("id").asString();
        String event = alice.post("/api/v1/calendar/events", """
                {"title":"Alice event","startsAt":"2027-02-01T04:00:00Z","endsAt":"2027-02-01T05:00:00Z"}""").json().get("id").asString();
        String tx = alice.post("/api/v1/finance/transactions", """
                {"occurredOn":"2027-02-01","amountMinor":100,"direction":"EXPENSE","description":"Alice coffee"}""").json().get("id").asString();
        String bill = alice.post("/api/v1/finance/bills", """
                {"provider":"Alice Gas","amountMinor":5000,"dueOn":"2027-02-10"}""").json().get("id").asString();
        String doc = alice.upload("/api/v1/documents", "alice.txt", "text/plain",
                "alice secret notes about electricity".getBytes(StandardCharsets.UTF_8)).json().get("document").get("id").asString();

        // Reads
        assertThat(bob.get("/api/v1/tasks/" + task).status()).isEqualTo(404);
        assertThat(bob.get("/api/v1/tasks").json().get("totalItems").asLong()).isZero();
        assertThat(bob.get("/api/v1/calendar/events/" + event).status()).isEqualTo(404);
        assertThat(bob.get("/api/v1/calendar/events?from=2027-01-31T00:00:00Z&to=2027-02-02T00:00:00Z").json().size()).isZero();
        assertThat(bob.get("/api/v1/finance/transactions?from=2027-01-01&to=2027-03-01").json().get("totalItems").asLong()).isZero();
        assertThat(bob.get("/api/v1/finance/bills").json().size()).isZero();
        assertThat(bob.get("/api/v1/documents/" + doc).status()).isEqualTo(404);
        assertThat(bob.get("/api/v1/documents/" + doc + "/content").status()).isEqualTo(404);
        assertThat(bob.get("/api/v1/documents/search?q=electricity").json().size()).isZero();

        // Writes
        assertThat(bob.patch("/api/v1/tasks/" + task, "{\"title\":\"hacked\"}").status()).isEqualTo(404);
        assertThat(bob.post("/api/v1/tasks/" + task + "/complete", null).status()).isEqualTo(404);
        assertThat(bob.delete("/api/v1/calendar/events/" + event).status()).isEqualTo(404);
        assertThat(bob.patch("/api/v1/finance/transactions/" + tx, "{\"amountMinor\":1}").status()).isEqualTo(404);
        assertThat(bob.patch("/api/v1/finance/bills/" + bill, "{\"paid\":true}").status()).isEqualTo(404);
        assertThat(bob.delete("/api/v1/documents/" + doc).status()).isEqualTo(404);
        String bobTask = bob.post("/api/v1/tasks", "{\"title\":\"Bob task\"}").json().get("id").asString();
        assertThat(bob.post("/api/v1/tasks/" + bobTask + "/dependencies", "{\"dependsOnTaskId\":\"" + task + "\"}").status()).isEqualTo(404);
        assertThat(bob.post("/api/v1/tasks", "{\"title\":\"sub\",\"parentTaskId\":\"" + task + "\"}").status()).isEqualTo(404);

        // Alice's data is untouched
        assertThat(alice.get("/api/v1/tasks/" + task).json().get("title").asString()).isEqualTo("Alice private task");
        assertThat(alice.get("/api/v1/documents/" + doc).status()).isEqualTo(200);
        assertThat(alice.patch("/api/v1/tasks/" + task, "{\"title\":\"ok\"}", Map.of()).status()).isEqualTo(200);
    }

    @Test
    void allModuleEndpointsRequireAuthentication() {
        ApiClient anon = newClient();
        for (String path : new String[] {"/api/v1/tasks", "/api/v1/calendar/events?from=2027-01-01T00:00:00Z&to=2027-01-02T00:00:00Z",
                "/api/v1/finance/summary", "/api/v1/documents"}) {
            assertThat(anon.get(path).status()).as(path).isEqualTo(401);
        }
    }
}
