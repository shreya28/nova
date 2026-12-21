package app.nova.agents.application;

import app.nova.agents.application.AgentViews.ApprovalView;
import app.nova.agents.domain.AgentTypes.ApprovalStatus;
import app.nova.agents.infrastructure.AgentStore;
import app.nova.identity.application.UserService;
import app.nova.shared.error.ApiException;
import app.nova.shared.events.EventPublisher;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** The approval inbox. Approving runs the stored, validated change as the user; the model is not asked again. */
@Service
public class ApprovalService {

    private static final Logger log = LoggerFactory.getLogger(ApprovalService.class);

    private final AgentStore store;
    private final Tools tools;
    private final UserService users;
    private final EventPublisher events;
    private final TransactionTemplate tx;
    private final JsonMapper json;
    private final Clock clock;

    public ApprovalService(AgentStore store, Tools tools, UserService users, EventPublisher events, TransactionTemplate tx, JsonMapper json, Clock clock) {
        this.store = store;
        this.tools = tools;
        this.users = users;
        this.events = events;
        this.tx = tx;
        this.json = json;
        this.clock = clock;
    }

    public List<ApprovalView> list(UUID userId, ApprovalStatus status) {
        store.expireOld(userId, clock.instant());
        return store.approvals(userId, status, 100).stream().map(a -> AgentViews.approval(a, json)).toList();
    }

    public int pendingCount(UUID userId) {
        store.expireOld(userId, clock.instant());
        return store.countPending(userId);
    }

    public ApprovalView approve(UUID userId, UUID id) {
        Instant now = clock.instant();
        store.expireOld(userId, now);
        if (!store.claim(userId, id, ApprovalStatus.EXECUTING, now)) throw notPending(userId, id);
        var a = store.findApproval(userId, id).orElseThrow(() -> ApiException.notFound("Approval request"));
        ApprovalStatus outcome;
        String result;
        try {
            result = tools.execute(new Tools.Ctx(userId, users.zoneOf(userId), now), a.tool(), json.readTree(a.argsJson()));
            outcome = ApprovalStatus.EXECUTED;
        } catch (ApiException | Tools.ToolException e) {
            result = "Couldn't do this: " + e.getMessage();
            outcome = ApprovalStatus.FAILED;
        } catch (RuntimeException e) {
            log.warn("Approved action {} failed: {}", a.tool(), e.getClass().getSimpleName());
            result = "Couldn't do this because of an unexpected error. Nothing was changed.";
            outcome = ApprovalStatus.FAILED;
        }
        ApprovalStatus finalOutcome = outcome;
        String finalResult = AgentService.truncate(result, 1000);
        tx.executeWithoutResult(s -> {
            store.settle(id, finalOutcome, finalResult);
            events.publish(userId, "approval", id, finalOutcome == ApprovalStatus.EXECUTED ? "approval.approved" : "approval.failed", Map.of("tool", a.tool()));
            if (a.runId() != null) store.completeRunIfSettled(a.runId());
        });
        return store.findApproval(userId, id).map(x -> AgentViews.approval(x, json)).orElseThrow();
    }

    public ApprovalView reject(UUID userId, UUID id) {
        Instant now = clock.instant();
        store.expireOld(userId, now);
        var a = store.findApproval(userId, id).orElseThrow(() -> ApiException.notFound("Approval request"));
        tx.executeWithoutResult(s -> {
            if (!store.claim(userId, id, ApprovalStatus.REJECTED, now)) throw notPending(userId, id);
            events.publish(userId, "approval", id, "approval.rejected", Map.of("tool", a.tool()));
            if (a.runId() != null) store.completeRunIfSettled(a.runId());
        });
        return store.findApproval(userId, id).map(x -> AgentViews.approval(x, json)).orElseThrow();
    }

    private ApiException notPending(UUID userId, UUID id) {
        var a = store.findApproval(userId, id).orElseThrow(() -> ApiException.notFound("Approval request"));
        return ApiException.conflict(switch (a.status()) {
            case EXECUTING -> "This change is already being made.";
            case EXECUTED -> "This change was already approved and made.";
            case REJECTED -> "This change was already rejected.";
            case EXPIRED -> "This request expired. Ask the agents again if you still want it.";
            case FAILED -> "This change was approved but couldn't be made.";
            case PENDING -> "This request can't be decided right now.";
        });
    }
}
