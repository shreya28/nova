package app.nova.agents.application;

import app.nova.agents.infrastructure.AgentStore.ApprovalRow;
import app.nova.agents.infrastructure.AgentStore.RunRow;
import app.nova.agents.infrastructure.AgentStore.StepRow;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/** What the API returns about runs, steps and approvals. */
public final class AgentViews {

    private AgentViews() {}

    public record ApprovalView(UUID id, UUID runId, String agent, String agentName, String tool, String summary, List<String> warnings,
                               String status, String result, Instant createdAt, Instant expiresAt, Instant decidedAt) {}

    public record StepView(int ordinal, String agent, String agentName, String tool, String permission, String why, String status,
                           String result, ApprovalView approval) {}

    public record RunView(UUID id, String goal, String status, String summary, String error, String model, Instant createdAt,
                          Instant finishedAt, List<StepView> steps) {}

    static String agentName(String key) {
        return AgentCatalog.find(key).map(AgentCatalog.AgentInfo::name).orElse(key);
    }

    static ApprovalView approval(ApprovalRow a, JsonMapper json) {
        List<String> warnings = new java.util.ArrayList<>();
        json.readTree(a.warningsJson()).forEach(w -> warnings.add(w.asString()));
        return new ApprovalView(a.id(), a.runId(), a.agent(), agentName(a.agent()), a.tool(), a.summary(), warnings, a.status().name(),
                a.result(), a.createdAt(), a.expiresAt(), a.decidedAt());
    }

    static StepView step(StepRow s, ApprovalView approval) {
        return new StepView(s.ordinal(), s.agent(), agentName(s.agent()), s.tool(), s.permission().name(), s.why(), s.status().name(),
                s.result(), approval);
    }

    static RunView run(RunRow r, List<StepView> steps) {
        return new RunView(r.id(), r.goal(), r.status().name(), r.summary(), r.error(), r.model(), r.createdAt(), r.finishedAt(), steps);
    }
}
