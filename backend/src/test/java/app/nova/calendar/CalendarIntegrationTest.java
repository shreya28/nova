package app.nova.calendar;

import static org.assertj.core.api.Assertions.assertThat;

import app.nova.support.ApiClient;
import app.nova.support.IntegrationTest;
import org.junit.jupiter.api.Test;

class CalendarIntegrationTest extends IntegrationTest {

    // Test user timezone is Asia/Kolkata (UTC+05:30): 09:00 IST = 03:30Z, 18:00 IST = 12:30Z.

    private String event(ApiClient c, String title, String start, String end) {
        var r = c.post("/api/v1/calendar/events", """
                {"title":"%s","startsAt":"%s","endsAt":"%s"}""".formatted(title, start, end));
        assertThat(r.status()).as(r.body()).isEqualTo(201);
        return r.json().get("id").asString();
    }

    @Test
    void rangeQueryReturnsOverlappingEventsInOrder() {
        ApiClient c = registeredClient();
        event(c, "Standup", "2027-01-11T04:00:00Z", "2027-01-11T04:30:00Z");
        event(c, "Design review", "2027-01-11T08:00:00Z", "2027-01-11T09:00:00Z");
        event(c, "Next week", "2027-01-18T04:00:00Z", "2027-01-18T05:00:00Z");
        var r = c.get("/api/v1/calendar/events?from=2027-01-11T00:00:00Z&to=2027-01-12T00:00:00Z");
        assertThat(r.json().size()).isEqualTo(2);
        assertThat(r.json().get(0).get("title").asString()).isEqualTo("Standup");
    }

    @Test
    void conflictsAndAvailability() {
        ApiClient c = registeredClient();
        event(c, "Client call", "2027-01-12T05:30:00Z", "2027-01-12T06:30:00Z");   // 11:00-12:00 IST
        event(c, "Dentist", "2027-01-12T06:00:00Z", "2027-01-12T07:00:00Z");       // 11:30-12:30 IST
        var conflicts = c.get("/api/v1/calendar/conflicts?from=2027-01-12T00:00:00Z&to=2027-01-13T00:00:00Z");
        assertThat(conflicts.json().size()).isEqualTo(1);
        assertThat(conflicts.json().get(0).get("overlapStart").asString()).isEqualTo("2027-01-12T06:00:00Z");
        assertThat(conflicts.json().get(0).get("overlapEnd").asString()).isEqualTo("2027-01-12T06:30:00Z");

        // Working day 09:00-18:00 IST on 12 Jan, busy 11:00-12:30 IST → free 09:00-11:00 and 12:30-18:00.
        var slots = c.get("/api/v1/calendar/availability?from=2027-01-11T18:30:00Z&to=2027-01-12T18:30:00Z&minMinutes=30");
        assertThat(slots.status()).as(slots.body()).isEqualTo(200);
        assertThat(slots.json().size()).isEqualTo(2);
        assertThat(slots.json().get(0).get("start").asString()).isEqualTo("2027-01-12T03:30:00Z");
        assertThat(slots.json().get(0).get("end").asString()).isEqualTo("2027-01-12T05:30:00Z");
        assertThat(slots.json().get(1).get("start").asString()).isEqualTo("2027-01-12T07:00:00Z");
        assertThat(slots.json().get(1).get("minutes").asLong()).isEqualTo(330);
    }

    @Test
    void updateAndValidation() {
        ApiClient c = registeredClient();
        String id = event(c, "Gym", "2027-01-13T01:00:00Z", "2027-01-13T02:00:00Z");
        var moved = c.patch("/api/v1/calendar/events/" + id, "{\"startsAt\":\"2027-01-13T12:00:00Z\",\"endsAt\":\"2027-01-13T13:00:00Z\"}");
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(moved.header("ETag")).isEqualTo("\"1\"");
        assertThat(c.patch("/api/v1/calendar/events/" + id, "{\"endsAt\":\"2027-01-13T11:00:00Z\"}").status()).isEqualTo(400);
        assertThat(c.post("/api/v1/calendar/events", """
                {"title":"Backwards","startsAt":"2027-01-13T05:00:00Z","endsAt":"2027-01-13T04:00:00Z"}""").status()).isEqualTo(400);
        assertThat(c.get("/api/v1/calendar/events?from=2027-01-01T00:00:00Z&to=2027-12-01T00:00:00Z").status()).isEqualTo(400);
        assertThat(c.delete("/api/v1/calendar/events/" + id).status()).isEqualTo(204);
    }
}
