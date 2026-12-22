package app.nova.automations.application;

import app.nova.automations.infrastructure.AutomationStore;
import app.nova.automations.infrastructure.AutomationStore.AutomationRow;
import app.nova.automations.infrastructure.AutomationStore.ExecutionRow;
import app.nova.calendar.application.CalendarService;
import app.nova.documents.application.DocumentService;
import app.nova.finance.application.FinanceService;
import app.nova.identity.application.UserService;
import app.nova.shared.Ids;
import app.nova.shared.error.ApiException;
import app.nova.shared.events.EventEnvelope;
import app.nova.shared.events.EventPublisher;
import app.nova.tasks.application.TaskService;
import app.nova.tasks.domain.Task;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs automations: on matching events (from Kafka) and at their daily time (from the scheduler). Each trigger runs
 * an automation at most once (executions are keyed by trigger), conditions are checked against facts loaded from the
 * user's own data, and the action is either performed or, in ASK mode, held for the user's approval.
 */
@Service
public class AutomationEngine {

    private static final Logger log = LoggerFactory.getLogger(AutomationEngine.class);
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);
    private static final LocalTime TASK_DUE_TIME = LocalTime.of(9, 0);

    private final AutomationStore store;
    private final TaskService tasks;
    private final FinanceService finance;
    private final CalendarService calendar;
    private final DocumentService documents;
    private final NotificationService notifications;
    private final BriefingService briefings;
    private final UserService users;
    private final EventPublisher events;
    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate txNew;

    public AutomationEngine(AutomationStore store, TaskService tasks, FinanceService finance, CalendarService calendar, DocumentService documents,
                            NotificationService notifications, BriefingService briefings, UserService users, EventPublisher events, JdbcTemplate jdbc,
                            JsonMapper json, Clock clock, PlatformTransactionManager txManager) {
        this.store = store;
        this.tasks = tasks;
        this.finance = finance;
        this.calendar = calendar;
        this.documents = documents;
        this.notifications = notifications;
        this.briefings = briefings;
        this.users = users;
        this.events = events;
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        this.txNew = new TransactionTemplate(txManager);
        this.txNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    // ---------- triggers ----------

    /** Handles one event from Kafka. Returns how many automations it started. */
    public int onEvent(EventEnvelope e) {
        if (e.userId() == null || e.aggregateId() == null || !AutomationRules.TRIGGER_FIELDS.containsKey(e.type())) return 0;
        List<AutomationRow> matching = store.activeForEvent(e.userId(), e.type());
        if (matching.isEmpty()) return 0;
        // A task an automation created must not trigger "task created" automations again (no loops).
        if ("task.created".equals(e.type()) && createdByAutomation(e.userId(), "task:" + e.aggregateId())) return 0;
        Map<String, Object> facts = factsFor(e.userId(), e.type(), e.aggregateId());
        if (facts == null) return 0; // the record is gone (deleted since)
        int n = 0;
        for (AutomationRow a : matching) if (execute(a, "event:" + e.id(), facts) != null) n++;
        return n;
    }

    /** Runs every scheduled automation that is due. Each runs once per local day, however often this is called. */
    public int runDue() {
        Instant now = clock.instant();
        List<AutomationRow> due = tx.execute(s -> {
            List<AutomationRow> rows = store.lockDue(now, 50);
            List<AutomationRow> run = new ArrayList<>();
            for (AutomationRow a : rows) {
                ZoneId zone = users.zoneOf(a.userId());
                store.scheduled(a.id(), now, AutomationService.nextOccurrence(now, zone, a.scheduleTime()));
                // Scheduled under a time zone the user has since changed: just move it to the right local time.
                // (Up to an hour off is a daylight-saving shift, which still runs.)
                long off = Math.abs(java.time.Duration.between(a.scheduleTime(), a.nextRunAt().atZone(zone).toLocalTime()).toMinutes());
                if (Math.min(off, 1440 - off) <= 60) run.add(a);
            }
            return run;
        });
        int n = 0;
        for (AutomationRow a : due) {
            ZoneId zone = users.zoneOf(a.userId());
            LocalDate slot = a.nextRunAt().atZone(zone).toLocalDate();
            if (execute(a, "schedule:" + slot, scheduleFacts(slot)) != null) n++;
        }
        return n;
    }

    /** "Run now" from the UI: only for daily automations, which don't need an event to supply facts. */
    UUID runManually(AutomationRow a) {
        if (!"SCHEDULE".equals(a.triggerType()))
            throw ApiException.badRequest("This automation runs when its event happens, so it can't be run by hand.");
        LocalDate today = LocalDate.now(clock.withZone(users.zoneOf(a.userId())));
        return execute(a, "manual:" + Ids.newId(clock), scheduleFacts(today));
    }

    // ---------- execution ----------

    /** Returns the execution id, or null when this trigger had already reached this automation. */
    UUID execute(AutomationRow a, String triggerRef, Map<String, Object> facts) {
        UUID execId = Ids.newId(clock);
        try {
            Boolean started = tx.execute(s -> {
                if (!store.startExecution(execId, a.id(), a.userId(), triggerRef, clock.instant())) return false;
                List<AutomationRules.Condition> conditions = json.readValue(a.conditionsJson(), new TypeReference<List<AutomationRules.Condition>>() {});
                if (!AutomationRules.matches(conditions, facts)) {
                    store.finishExecution(execId, "SKIPPED", null, "Conditions not met.", null, clock.instant());
                    return true;
                }
                Map<String, Object> planned = plan(a, facts);
                String plannedJson = json.writeValueAsString(planned);
                if ("ASK".equals(a.approvalMode())) {
                    store.finishExecution(execId, "AWAITING_APPROVAL", plannedJson, "Waiting for your approval.", null, clock.instant());
                    notifications.notify(a.userId(), "AUTOMATION", "Approve: " + describe(planned), "From your automation “" + a.name() + "”.",
                            "/automations", "approval:" + execId);
                } else {
                    String out = perform(a.userId(), planned, execId);
                    store.finishExecution(execId, "SUCCEEDED", plannedJson, "Done: " + describe(planned) + ".", out, clock.instant());
                }
                store.ran(a.id(), clock.instant());
                events.publish(a.userId(), "automation", a.id(), "automation.ran", Map.of("trigger", triggerRef.substring(0, triggerRef.indexOf(':'))));
                return true;
            });
            return Boolean.TRUE.equals(started) ? execId : null;
        } catch (RuntimeException ex) {
            // Everything above rolled back; record the failure on its own so it shows in the history. Not retried.
            String detail = ex instanceof ApiException api ? "Couldn't run: " + api.getMessage() : "Couldn't run (" + ex.getClass().getSimpleName() + ").";
            try {
                txNew.executeWithoutResult(s -> {
                    if (store.startExecution(execId, a.id(), a.userId(), triggerRef, clock.instant()))
                        store.finishExecution(execId, "FAILED", null, detail, null, clock.instant());
                });
            } catch (RuntimeException recordError) {
                log.warn("Could not record failed automation run {}: {}", a.id(), recordError.getClass().getSimpleName());
            }
            log.warn("Automation {} failed: {}", a.id(), ex.getClass().getSimpleName());
            return execId;
        }
    }

    /** Performs an action the user approved. Runs inside the caller's transaction. */
    void performApproved(UUID userId, ExecutionRow e) {
        var a = store.find(userId, e.automationId()).orElseThrow(() -> ApiException.notFound("Automation"));
        if (!"ACTIVE".equals(a.status())) throw ApiException.conflict("This automation is paused. Resume it to approve its actions, or reject this one.");
        Map<String, Object> planned = json.readValue(e.plannedJson(), new TypeReference<Map<String, Object>>() {});
        String out = perform(userId, planned, e.id());
        store.finishExecution(e.id(), "SUCCEEDED", e.plannedJson(), "Approved by you. Done: " + describe(planned) + ".", out, clock.instant());
    }

    /** Works out exactly what the action will do (rendered text, due time), so it can be shown before approval. */
    Map<String, Object> plan(AutomationRow a, Map<String, Object> facts) {
        Map<String, Object> params = json.readValue(a.paramsJson(), new TypeReference<Map<String, Object>>() {});
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("action", a.actionType());
        p.put("automation", a.name());
        switch (a.actionType()) {
            case "CREATE_TASK" -> {
                p.put("title", text(AutomationRules.render((String) params.get("title"), facts), a.name(), 200));
                ZoneId zone = users.zoneOf(a.userId());
                LocalDate base = facts.get("_date") instanceof LocalDate d ? d : LocalDate.now(clock.withZone(zone));
                int offset = params.get("dueOffsetDays") instanceof Integer i ? i : 0;
                Instant due = base.plusDays(offset).atTime(TASK_DUE_TIME).atZone(zone).toInstant();
                Instant now = clock.instant();
                // A reminder that would already be late (the bill is due tomorrow, the reminder was for 3 days before) is due within the hour.
                if (due.isBefore(now)) due = now.truncatedTo(ChronoUnit.HOURS).plus(1, ChronoUnit.HOURS);
                p.put("dueAt", due.toString());
                p.put("priority", params.get("priority") instanceof Integer i ? i : 2);
            }
            case "NOTIFY" -> {
                p.put("title", text(AutomationRules.render((String) params.get("title"), facts), a.name(), 200));
                p.put("body", text(AutomationRules.render((String) params.get("body"), facts), "", 1000));
            }
            default -> p.put("title", "Prepare today’s briefing");
        }
        return p;
    }

    private String perform(UUID userId, Map<String, Object> planned, UUID execId) {
        String action = (String) planned.get("action");
        String automation = (String) planned.get("automation");
        switch (action) {
            case "CREATE_TASK" -> {
                Instant due = Instant.parse((String) planned.get("dueAt"));
                Instant now = clock.instant();
                if (due.isBefore(now)) due = now.truncatedTo(ChronoUnit.HOURS).plus(1, ChronoUnit.HOURS); // approved late
                Task t = tasks.create(userId, new TaskService.TaskFields((String) planned.get("title"), "Created by your automation “" + automation + "”.",
                        ((Number) planned.get("priority")).intValue(), due, false, null, false, null, false, null, null));
                return "task:" + t.getId();
            }
            case "NOTIFY" -> {
                notifications.notify(userId, "AUTOMATION", (String) planned.get("title"), (String) planned.get("body"), null, "automation-run:" + execId);
                return "notification:" + execId;
            }
            default -> {
                BriefingService.Briefing b = briefings.today(userId, true);
                notifications.notify(userId, "BRIEFING", "Your briefing for " + b.date().getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " is ready",
                        String.join(" ", b.highlights()), "/", "briefing:" + b.date() + ":" + execId);
                return "briefing:" + b.date();
            }
        }
    }

    /** Filled-in text is trimmed to fit, and falls back when the placeholders were all empty. */
    static String text(String rendered, String fallback, int max) {
        String s = rendered == null ? "" : rendered.strip();
        if (s.isEmpty()) s = fallback;
        return s.length() > max ? s.substring(0, max - 1).strip() + "…" : s;
    }

    static String describe(Map<String, Object> planned) {
        return switch ((String) planned.get("action")) {
            case "CREATE_TASK" -> "create the task “" + planned.get("title") + "”";
            case "NOTIFY" -> "notify you: “" + planned.get("title") + "”";
            default -> "prepare today’s briefing";
        };
    }

    // ---------- facts ----------

    /** Facts about the record behind an event, for conditions and {placeholders}. Null when it no longer exists. */
    Map<String, Object> factsFor(UUID userId, String type, UUID id) {
        Map<String, Object> f = new LinkedHashMap<>();
        ZoneId zone = users.zoneOf(userId);
        switch (type) {
            case "finance.bill_created" -> {
                var b = finance.bill(userId, id).orElse(null);
                if (b == null) return null;
                f.put("provider", b.getProvider());
                f.put("amount", b.getAmountMinor() / 100.0);
                f.put("dueOn", b.getDueOn().toString());
                f.put("fromDocument", b.getSourceDocumentId() != null);
                f.put("_date", b.getDueOn());
            }
            case "task.created" -> {
                Task t;
                try {
                    t = tasks.get(userId, id);
                } catch (ApiException e) {
                    return null;
                }
                f.put("title", t.getTitle());
                f.put("priority", (int) t.getPriority());
                if (t.getDueAt() != null) {
                    LocalDate d = t.getDueAt().atZone(zone).toLocalDate();
                    f.put("dueOn", d.toString());
                    f.put("_date", d);
                }
            }
            case "calendar.event_created" -> {
                app.nova.calendar.domain.CalendarEvent ev;
                try {
                    ev = calendar.get(userId, id);
                } catch (ApiException e) {
                    return null;
                }
                f.put("title", ev.getTitle());
                if (ev.getLocation() != null) f.put("location", ev.getLocation());
                LocalDate d = ev.getStartsAt().atZone(zone).toLocalDate();
                f.put("startsOn", d.toString());
                f.put("startsAt", HM.format(ev.getStartsAt().atZone(zone)));
                f.put("_date", d);
            }
            default -> { // document.uploaded, pipeline.needs_review
                var d = documents.find(userId, id).orElse(null);
                if (d == null) return null;
                f.put("filename", d.getFilename());
                if (d.getDocumentType() != null) f.put("documentType", d.getDocumentType());
            }
        }
        return f;
    }

    static Map<String, Object> scheduleFacts(LocalDate day) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("date", day.toString());
        f.put("weekday", day.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH));
        f.put("_date", day);
        return f;
    }

    private boolean createdByAutomation(UUID userId, String outputRef) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from automation_execution where user_id = ? and output_ref = ?)",
                Boolean.class, userId, outputRef));
    }

    List<String> knownTriggers() {
        return new ArrayList<>(AutomationRules.TRIGGER_FIELDS.keySet());
    }
}
