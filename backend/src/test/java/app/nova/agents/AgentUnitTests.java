package app.nova.agents;

import app.nova.shared.Inr;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.nova.agents.application.AgentService;
import app.nova.agents.application.DateHints;
import app.nova.agents.application.Planner;
import app.nova.agents.application.Tools;
import app.nova.agents.domain.AgentTypes.Permission;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class AgentUnitTests {

    /** Monday 21 December 2026, 10:00 in Chennai. */
    private static final ZonedDateTime NOW = ZonedDateTime.of(2026, 12, 21, 10, 0, 0, 0, ZoneId.of("Asia/Kolkata"));

    @Test
    void datePhrasesAreResolvedInCodeNotByTheModel() {
        assertThat(DateHints.resolve("What do I have on tomorrow and am I free in the afternoon?", NOW))
                .containsExactly("\"tomorrow\" = Tuesday 2026-12-22", "\"afternoon\" = 12:00 to 17:00");
        assertThat(DateHints.resolve("Add a task to renew my passport by 15 January", NOW))
                .containsExactly("\"15 January\" = Friday 2027-01-15"); // never in the past
        assertThat(DateHints.resolve("Schedule a dentist appointment on Wednesday at 4pm for an hour", NOW))
                .containsExactly("\"on Wednesday\" = Wednesday 2026-12-23", "\"4pm\" = 16:00", "\"for an hour\" = 60 minutes");
        assertThat(DateHints.resolve("next Monday at 9:30am for half an hour", NOW))
                .containsExactly("\"next Monday\" = Monday 2026-12-28", "\"9:30am\" = 09:30", "\"for half an hour\" = 30 minutes");
        assertThat(DateHints.resolve("this weekend", NOW)).containsExactly("\"this weekend\" = from Saturday 2026-12-26 to Sunday 2026-12-27");
        assertThat(DateHints.resolve("in 3 days, March 5th and 2027-02-10", NOW))
                .contains("\"in 3 days\" = Thursday 2026-12-24", "\"March 5th\" = Friday 2027-03-05", "\"2027-02-10\" = Wednesday 2027-02-10");
        assertThat(DateHints.resolve("31 February", NOW)).containsExactly("\"31 February\" = not a valid date");
        assertThat(DateHints.resolve("How much did I spend?", NOW)).isEmpty();
    }

    @Test
    void rupeesUseIndianGrouping() {
        assertThat(Inr.format(12345650)).isEqualTo("₹1,23,456.50");
        assertThat(Inr.format(100000)).isEqualTo("₹1,000");
        assertThat(Inr.format(1000000000)).isEqualTo("₹1,00,00,000");
        assertThat(Inr.format(99)).isEqualTo("₹0.99");
        assertThat(Inr.format(-250000)).isEqualTo("-₹2,500");
    }

    @Test
    void thePlannerPromptListsOnlyOfferedToolsAndNoToolCanMoveMoney() {
        var offered = Tools.all().stream().filter(t -> !t.agent().equals("schedule")).toList();
        String prompt = Planner.systemPrompt(offered);
        assertThat(prompt).contains("tasks.create").contains("(the user reviews it first)").doesNotContain("calendar.");
        assertThat(prompt).contains("Copy dates from RESOLVED DATES").doesNotContain("December").doesNotContain("NOW:");
        // The clock and resolved dates go with the request, keeping the instructions identical between runs.
        assertThat(Planner.userPrompt("Call mum tomorrow", NOW))
                .contains("NOW: Monday 21 December 2026, 10:00, timezone Asia/Kolkata").contains("REQUEST: Call mum tomorrow")
                .contains("\"tomorrow\" = Tuesday 2026-12-22");
        // Finance tools are read-only; there is no tool that pays, transfers, deletes or sends anything.
        assertThat(Tools.all()).filteredOn(t -> t.agent().equals("finance")).allMatch(t -> t.permission() == Permission.READ);
        assertThat(Tools.all()).noneMatch(t -> t.name().matches("(?i).*(pay|transfer|delete|send|share|connect).*"));
    }

    @Test
    void unreadablePlansAreRejectedAndLongPlansAreCapped() {
        Planner planner = new Planner(null, JsonMapper.builder().build());
        var parse = (java.util.function.Function<String, java.util.List<Planner.PlannedStep>>) raw -> invokeParse(planner, raw);
        assertThatThrownBy(() -> parse.apply("not json")).isInstanceOf(Planner.PlanException.class);
        assertThatThrownBy(() -> parse.apply("{\"steps\":\"x\"}")).isInstanceOf(Planner.PlanException.class);
        String eight = "{\"steps\":[" + String.join(",", java.util.Collections.nCopies(8, "{\"tool\":\"tasks.list\",\"args\":{},\"why\":\"w\"}")) + "]}";
        assertThat(parse.apply(eight)).hasSize(Planner.MAX_STEPS);
        assertThat(parse.apply("{\"steps\":[{\"tool\":\"tasks.list\",\"args\":\"oops\",\"why\":\"w\"}]}").getFirst().args().isObject()).isTrue();
        // "none" is how the model says nothing fits; it never becomes a step.
        assertThat(parse.apply("{\"steps\":[{\"tool\":\"none\",\"args\":{},\"why\":\"no tool orders food\"}]}")).isEmpty();
    }

    private static java.util.List<Planner.PlannedStep> invokeParse(Planner p, String raw) {
        try {
            var m = Planner.class.getDeclaredMethod("parse", String.class, Set.class);
            m.setAccessible(true);
            @SuppressWarnings("unchecked")
            var out = (java.util.List<Planner.PlannedStep>) m.invoke(p, raw, Set.of("tasks.list"));
            return out;
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw (RuntimeException) e.getCause();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void questionsAboutFutureSpendingGetTheForecastNotThisMonthsActuals() {
        JsonMapper json = JsonMapper.builder().build();
        var summary = new Planner.PlannedStep("finance.summary", json.createObjectNode(), "t");
        var all = Tools.all();
        var swapped = AgentService.preferForecast("How much will I spend this month?", java.util.List.of(summary), all, "2026-12");
        assertThat(swapped).extracting(Planner.PlannedStep::tool).containsExactly("insights.forecast");
        assertThat(AgentService.preferForecast("What's my spending forecast?", java.util.List.of(new Planner.PlannedStep("finance.summary",
                json.createObjectNode().put("month", "2026-12"), "t")), all, "2026-12")).extracting(Planner.PlannedStep::tool).containsExactly("insights.forecast");
        // Past questions, another month, or the Predictive agent switched off: unchanged.
        assertThat(AgentService.preferForecast("How much did I spend this month?", java.util.List.of(summary), all, "2026-12")).containsExactly(summary);
        var nov = new Planner.PlannedStep("finance.summary", json.createObjectNode().put("month", "2026-11"), "t");
        assertThat(AgentService.preferForecast("How much will I spend compared with November?", java.util.List.of(nov), all, "2026-12")).containsExactly(nov);
        var noPredictive = all.stream().filter(t -> !t.agent().equals("predictive")).toList();
        assertThat(AgentService.preferForecast("How much will I spend this month?", java.util.List.of(summary), noPredictive, "2026-12")).containsExactly(summary);
    }
}
