package app.nova.automations.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.nova.shared.error.ApiException;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AutomationRulesTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Test
    void validatesTriggersActionsConditionsAndPlaceholders() {
        AutomationRules.validate("EVENT", "finance.bill_created", null,
                List.of(new AutomationRules.Condition("amount", "gte", 500)), "CREATE_TASK", Map.of("title", "Pay {provider} ({amount})", "dueOffsetDays", -3));
        AutomationRules.validate("SCHEDULE", null, LocalTime.of(8, 0), List.of(), "BRIEFING", Map.of());
        assertThatThrownBy(() -> AutomationRules.validate("EVENT", "finance.bill_created", null, List.of(), "NOTIFY", Map.of("title", "Hi {nope}")))
                .isInstanceOf(ApiException.class).hasMessageContaining("{nope} isn't available");
        assertThatThrownBy(() -> AutomationRules.validate("EVENT", "task.created", null, List.of(), "BRIEFING", Map.of()))
                .hasMessageContaining("daily time");
        assertThatThrownBy(() -> AutomationRules.validate("EVENT", "finance.bill_created", null,
                List.of(new AutomationRules.Condition("provider", "gte", 5)), "NOTIFY", Map.of("title", "x"))).hasMessageContaining("doesn't work");
        assertThatThrownBy(() -> AutomationRules.validate("EVENT", "finance.bill_created", null,
                List.of(new AutomationRules.Condition("amount", "gte", "lots")), "NOTIFY", Map.of("title", "x"))).hasMessageContaining("number");
        assertThatThrownBy(() -> AutomationRules.validate("EVENT", "user.registered", null, List.of(), "NOTIFY", Map.of("title", "x")))
                .hasMessageContaining("Unknown trigger");
        assertThatThrownBy(() -> AutomationRules.validate("SCHEDULE", null, null, List.of(), "BRIEFING", Map.of())).hasMessageContaining("needs a time");
        assertThatThrownBy(() -> AutomationRules.validate("EVENT", "finance.bill_created", null, List.of(), "CREATE_TASK",
                Map.of("title", "x", "dueOffsetDays", 400))).hasMessageContaining("between -60 and 60");
        assertThatThrownBy(() -> AutomationRules.validate("EVENT", "finance.bill_created", null, List.of(), "CREATE_TASK",
                Map.of("title", "x", "sendEmailTo", "a@b.c"))).hasMessageContaining("Unknown task setting");
    }

    @Test
    void matchesConditionsAndRendersPlainTextWithIndianRupees() {
        Map<String, Object> facts = Map.of("provider", "City Power", "amount", 123456.5, "fromDocument", true);
        assertThat(AutomationRules.matches(List.of(new AutomationRules.Condition("amount", "gte", 500),
                new AutomationRules.Condition("provider", "contains", "power")), facts)).isTrue();
        assertThat(AutomationRules.matches(List.of(new AutomationRules.Condition("amount", "lte", 500)), facts)).isFalse();
        assertThat(AutomationRules.matches(List.of(new AutomationRules.Condition("fromDocument", "equals", true)), facts)).isTrue();
        assertThat(AutomationRules.matches(List.of(new AutomationRules.Condition("dueOn", "equals", "x")), facts)).isFalse();
        assertThat(AutomationRules.render("Pay {provider} bill ({amount})", facts)).isEqualTo("Pay City Power bill (₹1,23,456.50)");
        assertThat(AutomationRules.rupees(1840)).isEqualTo("₹1,840");
        assertThat(AutomationRules.render("<b>{provider}</b> $1 \\\\ {missing}", Map.of("provider", "A$1"))).isEqualTo("<b>A$1</b> $1 \\\\");
    }

    @Test
    void quietHoursHoldNotificationsUntilTheyEndIncludingOvernight() {
        LocalTime start = LocalTime.of(22, 0);
        LocalTime end = LocalTime.of(7, 0);
        Instant at2330 = Instant.parse("2026-12-22T18:00:00Z"); // 23:30 IST
        assertThat(NotificationService.deliverAfter(at2330, IST, start, end)).isEqualTo(Instant.parse("2026-12-23T01:30:00Z")); // 07:00 IST next day
        Instant at0300 = Instant.parse("2026-12-22T21:30:00Z"); // 03:00 IST on the 23rd
        assertThat(NotificationService.deliverAfter(at0300, IST, start, end)).isEqualTo(Instant.parse("2026-12-23T01:30:00Z"));
        Instant noon = Instant.parse("2026-12-22T06:30:00Z");
        assertThat(NotificationService.deliverAfter(noon, IST, start, end)).isEqualTo(noon);
        // A daytime window (13:00–14:00).
        Instant at1330 = Instant.parse("2026-12-22T08:00:00Z");
        assertThat(NotificationService.deliverAfter(at1330, IST, LocalTime.of(13, 0), LocalTime.of(14, 0))).isEqualTo(Instant.parse("2026-12-22T08:30:00Z"));
    }

    @Test
    void dailyAutomationsRunAtTheirNextLocalTime() {
        Instant morning = Instant.parse("2026-12-22T01:00:00Z"); // 06:30 IST
        assertThat(AutomationService.nextOccurrence(morning, IST, LocalTime.of(8, 0))).isEqualTo(Instant.parse("2026-12-22T02:30:00Z"));
        Instant evening = Instant.parse("2026-12-22T14:00:00Z"); // 19:30 IST
        assertThat(AutomationService.nextOccurrence(evening, IST, LocalTime.of(8, 0))).isEqualTo(Instant.parse("2026-12-23T02:30:00Z"));
    }
}
