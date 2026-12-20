package app.nova.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import app.nova.activity.application.ActivityService;
import app.nova.shared.events.EventEnvelope;
import app.nova.shared.events.EventPublisher;
import app.nova.support.ApiClient;
import app.nova.support.IntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;

class EventsIntegrationTest extends IntegrationTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired EventPublisher publisher;
    @Autowired ActivityService activity;
    @Autowired StringRedisTemplate redis;

    private String userId(ApiClient c) {
        return c.get("/api/v1/me").json().get("id").asString();
    }

    private long activityCount(ApiClient c, String type) {
        var items = c.get("/api/v1/activity").json().get("items");
        long n = 0;
        for (var i : items) if (i.get("type").asString().equals(type)) n++;
        return n;
    }

    @Test
    void taskChangesFlowThroughOutboxAndKafkaIntoTheActivityFeed() {
        ApiClient c = registeredClient();
        String taskId = c.post("/api/v1/tasks", """
                {"title":"Renew passport","priority":2}""").json().get("id").asString();
        c.post("/api/v1/tasks/" + taskId + "/complete", null);

        // The outbox row is committed with the change, then relayed and marked published.
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "select count(*) from outbox_event where aggregate_id = ?::uuid and published_at is not null", Long.class, taskId)).isEqualTo(2));
        // ...and the Kafka consumer projected it into the user's activity history.
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            assertThat(activityCount(c, "task.created")).isEqualTo(1);
            assertThat(activityCount(c, "task.completed")).isEqualTo(1);
            assertThat(activityCount(c, "user.registered")).isEqualTo(1);
        });

        // Payloads carry facts, not personal content.
        String payload = jdbc.queryForObject("select payload::text from outbox_event where aggregate_id = ?::uuid and event_type = 'task.created'",
                String.class, taskId);
        assertThat(payload).contains("\"priority\"").doesNotContain("passport");
    }

    @Test
    void activityFeedIsScopedToTheUser() {
        ApiClient a = registeredClient();
        ApiClient b = registeredClient();
        a.post("/api/v1/tasks", """
                {"title":"Private task"}""");
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(activityCount(a, "task.created")).isEqualTo(1));
        assertThat(activityCount(b, "task.created")).isZero();
        assertThat(b.get("/api/v1/activity?aggregateType=task").json().get("totalItems").asLong()).isZero();
        assertThat(b.get("/api/v1/activity?aggregateType=nonsense").status()).isEqualTo(400);
        assertThat(newClient().get("/api/v1/activity").status()).isEqualTo(401);
    }

    @Test
    void failedChangesProduceNoEvents() {
        ApiClient c = registeredClient();
        String first = c.post("/api/v1/tasks", """
                {"title":"Collect documents"}""").json().get("id").asString();
        String second = c.post("/api/v1/tasks", """
                {"title":"Submit application"}""").json().get("id").asString();
        c.post("/api/v1/tasks/" + second + "/dependencies", """
                {"dependsOnTaskId":"%s"}""".formatted(first));
        assertThat(c.post("/api/v1/tasks/" + second + "/complete", null).status()).isEqualTo(409);
        assertThat(jdbc.queryForObject("select count(*) from outbox_event where aggregate_id = ?::uuid and event_type = 'task.completed'",
                Long.class, second)).isZero();
    }

    @Test
    void publishingOutsideATransactionIsRejected() {
        assertThatThrownBy(() -> publisher.publish(UUID.randomUUID(), "task", UUID.randomUUID(), "task.created", Map.of()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void redeliveredEventsAreRecordedOnceAndDeletedAccountsAreSkipped() {
        ApiClient c = registeredClient();
        UUID user = UUID.fromString(userId(c));
        var event = new EventEnvelope(UUID.randomUUID(), "task.created", user, "task", UUID.randomUUID(), Instant.now(), Map.of());
        assertThat(activity.record(event)).isTrue();
        assertThat(activity.record(event)).isFalse();

        var ghost = new EventEnvelope(UUID.randomUUID(), "task.created", UUID.randomUUID(), "task", UUID.randomUUID(), Instant.now(), Map.of());
        assertThat(activity.record(ghost)).isFalse();
    }

    @Test
    void accountDeletionEmitsAnEventThatOutlivesTheAccount() {
        ApiClient c = registeredClient();
        String user = userId(c);
        assertThat(c.delete("/api/v1/me").status()).isEqualTo(204);
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "select count(*) from outbox_event where user_id = ?::uuid and event_type = 'user.account_deleted' and published_at is not null",
                Long.class, user)).isEqualTo(1));
        assertThat(jdbc.queryForObject("select count(*) from activity_entry where user_id = ?::uuid", Long.class, user)).isZero();
    }

    @Test
    void loginLimiterStoresOnlyAHashOfTheEmailInRedis() {
        String email = uniqueEmail();
        ApiClient c = newClient();
        c.post("/api/v1/auth/login", """
                {"email":"%s","password":"wrong-password-1"}""".formatted(email));
        var keys = redis.keys("nova:login-failures:*");
        assertThat(keys).isNotEmpty();
        assertThat(keys).noneMatch(k -> k.contains(email) || k.contains("@"));
        assertThat(keys).allMatch(k -> k.matches("nova:login-failures:[0-9a-f]{64}"));
        // Keys expire with the failure window, so nothing lingers.
        assertThat(redis.getExpire(keys.iterator().next())).isPositive();
    }
}
