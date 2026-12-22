package app.nova.automations.application;

import app.nova.automations.infrastructure.AutomationStore;
import app.nova.automations.infrastructure.AutomationStore.AutomationRow;
import app.nova.automations.infrastructure.AutomationStore.ExecutionRow;
import app.nova.identity.application.UserService;
import app.nova.shared.Ids;
import app.nova.shared.error.ApiException;
import app.nova.shared.events.EventPublisher;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Creating, changing, pausing and resuming automations, and deciding on executions that wait for approval. */
@Service
public class AutomationService {

    static final int MAX_AUTOMATIONS = 50;

    public record Definition(String name, String triggerType, String triggerEvent, LocalTime scheduleTime, List<Map<String, Object>> conditions,
                             String actionType, Map<String, Object> actionParams, String approvalMode) {}

    public record AutomationView(UUID id, String name, String triggerType, String triggerEvent, LocalTime scheduleTime,
                                 List<AutomationRules.Condition> conditions, String actionType, Map<String, Object> actionParams, String approvalMode,
                                 String status, String origin, Instant nextRunAt, Instant lastRunAt, Instant createdAt) {}

    public record ExecutionView(UUID id, UUID automationId, String automationName, String triggerRef, String status, Map<String, Object> planned,
                                String detail, String outputRef, Instant startedAt, Instant finishedAt) {}

    private final AutomationStore store;
    private final AutomationEngine engine;
    private final UserService users;
    private final EventPublisher events;
    private final JsonMapper json;
    private final Clock clock;

    public AutomationService(AutomationStore store, AutomationEngine engine, UserService users, EventPublisher events, JsonMapper json, Clock clock) {
        this.store = store;
        this.engine = engine;
        this.users = users;
        this.events = events;
        this.json = json;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<AutomationView> list(UUID userId) {
        return store.list(userId).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public AutomationView get(UUID userId, UUID id) {
        return view(store.find(userId, id).orElseThrow(() -> ApiException.notFound("Automation")));
    }

    /** Creates an automation. {@code origin} is USER for the user's own, AGENT when an approved agent proposal creates it. */
    @Transactional
    public AutomationView create(UUID userId, Definition d, String origin) {
        if (store.count(userId) >= MAX_AUTOMATIONS) throw ApiException.badRequest("You can have at most " + MAX_AUTOMATIONS + " automations.");
        Normalised n = normalise(d);
        Instant now = clock.instant();
        AutomationRow row = new AutomationRow(Ids.newId(clock), userId, n.name, n.triggerType, n.triggerEvent, n.scheduleTime, n.conditionsJson,
                n.actionType, n.paramsJson, n.approvalMode, "ACTIVE", origin, nextRun(userId, n.triggerType, n.scheduleTime, now), null, now, now);
        store.insert(row);
        events.publish(userId, "automation", row.id(), "automation.created", Map.of("trigger", n.triggerType, "action", n.actionType, "origin", origin));
        return view(row);
    }

    @Transactional
    public AutomationView update(UUID userId, UUID id, Definition d) {
        AutomationRow cur = store.findForUpdate(userId, id).orElseThrow(() -> ApiException.notFound("Automation"));
        Normalised n = normalise(d);
        Instant now = clock.instant();
        AutomationRow row = new AutomationRow(cur.id(), userId, n.name, n.triggerType, n.triggerEvent, n.scheduleTime, n.conditionsJson, n.actionType,
                n.paramsJson, n.approvalMode, cur.status(), cur.origin(),
                "ACTIVE".equals(cur.status()) ? nextRun(userId, n.triggerType, n.scheduleTime, now) : null, cur.lastRunAt(), cur.createdAt(), now);
        store.update(row);
        return view(row);
    }

    /** Paused automations ignore their trigger completely; nothing is queued up to run on resume. */
    @Transactional
    public AutomationView setPaused(UUID userId, UUID id, boolean paused) {
        AutomationRow cur = store.findForUpdate(userId, id).orElseThrow(() -> ApiException.notFound("Automation"));
        String status = paused ? "PAUSED" : "ACTIVE";
        if (status.equals(cur.status())) return view(cur);
        Instant now = clock.instant();
        AutomationRow row = new AutomationRow(cur.id(), userId, cur.name(), cur.triggerType(), cur.triggerEvent(), cur.scheduleTime(), cur.conditionsJson(),
                cur.actionType(), cur.paramsJson(), cur.approvalMode(), status, cur.origin(),
                paused ? null : nextRun(userId, cur.triggerType(), cur.scheduleTime(), now), cur.lastRunAt(), cur.createdAt(), now);
        store.update(row);
        events.publish(userId, "automation", id, paused ? "automation.paused" : "automation.resumed");
        return view(row);
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        if (!store.delete(userId, id)) throw ApiException.notFound("Automation");
        events.publish(userId, "automation", id, "automation.deleted");
    }

    /** Runs an automation once now, as a test. Respects its approval mode. */
    public ExecutionView runNow(UUID userId, UUID id) {
        AutomationRow a = store.find(userId, id).orElseThrow(() -> ApiException.notFound("Automation"));
        UUID execId = engine.runManually(a);
        return executions(userId, id, null, 50).stream().filter(e -> e.id().equals(execId)).findFirst().orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<ExecutionView> executions(UUID userId, UUID automationId, String status, int limit) {
        if (status != null && !List.of("SUCCEEDED", "SKIPPED", "FAILED", "AWAITING_APPROVAL", "REJECTED").contains(status))
            throw ApiException.badRequest("Unknown status.");
        if (automationId != null) store.find(userId, automationId).orElseThrow(() -> ApiException.notFound("Automation"));
        return store.executions(userId, automationId, status, Math.clamp(limit, 1, 100)).stream().map(this::view).toList();
    }

    /** Approves an action that was waiting for the user, and performs it. */
    @Transactional
    public ExecutionView approve(UUID userId, UUID executionId) {
        ExecutionRow e = store.executionForUpdate(userId, executionId).orElseThrow(() -> ApiException.notFound("Execution"));
        if (!"AWAITING_APPROVAL".equals(e.status())) throw ApiException.conflict("This action is no longer waiting for approval.");
        engine.performApproved(userId, e);
        return view(store.executionForUpdate(userId, executionId).orElseThrow());
    }

    @Transactional
    public ExecutionView reject(UUID userId, UUID executionId) {
        ExecutionRow e = store.executionForUpdate(userId, executionId).orElseThrow(() -> ApiException.notFound("Execution"));
        if (!"AWAITING_APPROVAL".equals(e.status())) throw ApiException.conflict("This action is no longer waiting for approval.");
        store.finishExecution(e.id(), "REJECTED", e.plannedJson(), "You declined this action.", null, clock.instant());
        return view(store.executionForUpdate(userId, executionId).orElseThrow());
    }

    // ---------- helpers ----------

    private record Normalised(String name, String triggerType, String triggerEvent, LocalTime scheduleTime, String conditionsJson, String actionType,
                              String paramsJson, String approvalMode) {}

    private Normalised normalise(Definition d) {
        String name = d.name() == null ? "" : d.name().strip();
        if (name.isEmpty() || name.length() > 100) throw ApiException.badRequest("Give the automation a name of 1 to 100 characters.");
        String approval = d.approvalMode() == null ? "AUTO" : d.approvalMode();
        if (!List.of("AUTO", "ASK").contains(approval)) throw ApiException.badRequest("Approval must be AUTO or ASK.");
        LocalTime time = d.scheduleTime() == null ? null : d.scheduleTime().withSecond(0).withNano(0);
        var conditions = AutomationRules.parseConditions(d.conditions());
        Map<String, Object> params = d.actionParams() == null ? Map.of() : d.actionParams();
        AutomationRules.validate(d.triggerType(), d.triggerEvent(), time, conditions, d.actionType(), params);
        return new Normalised(name, d.triggerType(), d.triggerEvent(), time, json.writeValueAsString(conditions), d.actionType(),
                json.writeValueAsString(params), approval);
    }

    /** The next time a daily automation runs: today at its time if that is still ahead, otherwise tomorrow (user's timezone). */
    Instant nextRun(UUID userId, String triggerType, LocalTime time, Instant now) {
        if (!"SCHEDULE".equals(triggerType)) return null;
        return nextOccurrence(now, users.zoneOf(userId), time);
    }

    static Instant nextOccurrence(Instant now, ZoneId zone, LocalTime time) {
        ZonedDateTime local = now.atZone(zone);
        LocalDate d = local.toLocalDate();
        Instant today = d.atTime(time).atZone(zone).toInstant();
        return today.isAfter(now) ? today : d.plusDays(1).atTime(time).atZone(zone).toInstant();
    }

    private AutomationView view(AutomationRow r) {
        List<AutomationRules.Condition> conditions = json.readValue(r.conditionsJson(), new TypeReference<List<AutomationRules.Condition>>() {});
        Map<String, Object> params = json.readValue(r.paramsJson(), new TypeReference<Map<String, Object>>() {});
        return new AutomationView(r.id(), r.name(), r.triggerType(), r.triggerEvent(), r.scheduleTime(), conditions, r.actionType(), params,
                r.approvalMode(), r.status(), r.origin(), r.nextRunAt(), r.lastRunAt(), r.createdAt());
    }

    private ExecutionView view(ExecutionRow r) {
        Map<String, Object> planned = r.plannedJson() == null ? null : json.readValue(r.plannedJson(), new TypeReference<Map<String, Object>>() {});
        return new ExecutionView(r.id(), r.automationId(), r.automationName(), r.triggerRef(), r.status(), planned, r.detail(), r.outputRef(),
                r.startedAt(), r.finishedAt());
    }
}
