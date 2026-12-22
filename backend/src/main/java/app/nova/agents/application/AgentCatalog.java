package app.nova.agents.application;

import java.util.List;
import java.util.Optional;

/** The agents NOVA has, and which are live. Planned agents are shown honestly as not available yet. */
public final class AgentCatalog {

    private AgentCatalog() {}

    public record AgentInfo(String key, String name, String description, boolean live, Integer plannedPhase, boolean canSwitchOff) {}

    public static final List<AgentInfo> ALL = List.of(
            new AgentInfo("orchestrator", "Orchestrator", "Plans each request, delegates to the other agents and reports back. Reads your memory for context.", true, null, false),
            new AgentInfo("schedule", "Schedule", "Reads your calendar, finds free time and clashes, and proposes new events.", true, null, true),
            new AgentInfo("tasks", "Task Intelligence", "Reads your tasks and proposes new ones or marks them done.", true, null, true),
            new AgentInfo("finance", "Financial Intelligence", "Summarises spending, bills and subscriptions. Read-only: it can never move money.", true, null, true),
            new AgentInfo("documents", "Document Intelligence", "Finds answers in your uploaded documents.", true, null, true),
            new AgentInfo("predictive", "Predictive Intelligence", "Forecasts month-end spending, spots unusual expenses and works out what-ifs. Read-only.", true, null, true),
            new AgentInfo("wellness", "Wellness & Routine", "Compares your workload with your free time and describes when you usually get things done. Read-only.", true, null, true),
            new AgentInfo("notification", "Notification", "Sets in-app reminders, daily briefings and bill reminders, and respects quiet hours. Never sends anything outside NOVA.", true, null, true));

    public static Optional<AgentInfo> find(String key) {
        return ALL.stream().filter(a -> a.key().equals(key)).findFirst();
    }
}
