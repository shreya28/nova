package app.nova.agents.application;

import app.nova.shared.Inr;
import app.nova.agents.domain.AgentTypes.Permission;
import app.nova.calendar.application.CalendarService;
import app.nova.calendar.domain.CalendarEvent;
import app.nova.finance.application.FinanceService;
import app.nova.finance.domain.Bill;
import app.nova.finance.domain.Subscription;
import app.nova.intelligence.application.KnowledgeSearch;
import app.nova.intelligence.domain.MemoryItem;
import app.nova.insights.application.InsightViews;
import app.nova.insights.application.InsightsService;
import app.nova.insights.application.WellnessService;
import app.nova.tasks.application.TaskService;
import app.nova.tasks.domain.Task;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Every tool an agent can use. The model only chooses a tool and arguments; this class validates them, runs READ
 * tools as the requesting user, and turns WRITE tools into a preview that waits for approval. There is no tool that
 * moves money, connects accounts, sends anything outside the app or deletes data.
 */
@Component
public class Tools {

    public record Spec(String name, String agent, Permission permission, String signature, String description) {}

    /** {@code goal} is the user's own request (null when running an approved change); used to catch invented details. */
    public record Ctx(UUID userId, ZoneId zone, Instant now, String goal) {
        public Ctx(UUID userId, ZoneId zone, Instant now) { this(userId, zone, now, null); }
    }

    private static final Pattern PRIORITY_WORDS = Pattern.compile("(?i)\\b(urgent|urgently|important|priority|asap|high|critical)\\b");

    public sealed interface Outcome permits Read, Proposal {}

    /** Result of a READ tool: short text for the user and for the summary. */
    public record Read(String text) implements Outcome {}

    /** A WRITE tool's validated, normalised arguments plus what the user will be asked to approve. */
    public record Proposal(Map<String, Object> args, String summary, List<String> warnings) implements Outcome {}

    /** The model asked for something invalid; the message is shown to the user. */
    public static class ToolException extends RuntimeException {
        public ToolException(String message) { super(message); }
    }

    static final int MAX_LISTED = 25;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter DAY_YEAR = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);
    private static final Pattern LOCAL_DATE_TIME = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})(?:[T ](\\d{2}:\\d{2})(?::\\d{2}(?:\\.\\d+)?)?)?(?:Z|[+-]\\d{2}:?\\d{2})?$");

    private static final Map<String, Spec> SPECS = new LinkedHashMap<>();

    private static void spec(String name, String agent, Permission p, String signature, String description) {
        SPECS.put(name, new Spec(name, agent, p, signature, description));
    }

    static {
        spec("calendar.list", "schedule", Permission.READ, "{from: date, to: date}", "list calendar events");
        spec("calendar.freeSlots", "schedule", Permission.READ, "{from: datetime, to: datetime, minMinutes?: number}", "find free time");
        spec("calendar.conflicts", "schedule", Permission.READ, "{from: date, to: date}", "find overlapping events");
        spec("calendar.createEvent", "schedule", Permission.WRITE, "{title, start: datetime, end?: datetime, location?}", "propose a new event");
        spec("tasks.list", "tasks", Permission.READ, "{status?: OPEN|DONE, dueBefore?: date}", "list tasks");
        spec("tasks.create", "tasks", Permission.WRITE, "{title, dueAt?: datetime, priority?: 1-4 (1 is highest)}", "propose a new task");
        spec("tasks.complete", "tasks", Permission.WRITE, "{title}", "propose marking an open task done");
        spec("finance.summary", "finance", Permission.READ, "{month?: YYYY-MM}", "money already received and spent in a month so far, by category, and budgets (past figures, not a prediction)");
        spec("finance.bills", "finance", Permission.READ, "{status?: DUE|PAID}", "list bills");
        spec("finance.subscriptions", "finance", Permission.READ, "{}", "list active subscriptions");
        spec("documents.search", "documents", Permission.READ, "{query}", "search the user's uploaded documents (bills, receipts, statements, letters)");
        spec("insights.forecast", "predictive", Permission.READ, "{}", "predict how much the user WILL spend in total by the end of this month (questions like \"how much will I spend\"), with a range");
        spec("insights.anomalies", "predictive", Permission.READ, "{}", "find unusual expenses in the last 60 days");
        spec("insights.whatIf", "predictive", Permission.READ, "{category, changePercent: number (-50 means spend half as much)}", "estimate savings or extra cost from changing spending in one category");
        spec("wellness.workload", "wellness", Permission.READ, "{from?: date, to?: date}", "compare tasks due and meetings with free time, day by day");
        spec("wellness.patterns", "wellness", Permission.READ, "{}", "when the user usually gets tasks done, and how often on time");
        spec("notifications.list", "notification", Permission.READ, "{}", "list the user's recent in-app notifications and reminders");
        spec("notifications.remind", "notification", Permission.WRITE, "{title, at: datetime}", "propose an in-app reminder at a time (shown inside NOVA only; respects quiet hours)");
        spec("automations.list", "notification", Permission.READ, "{}", "list the user's automations and whether each is on");
        spec("automations.dailyBriefing", "notification", Permission.WRITE, "{time: HH:mm}", "propose a daily briefing at a time each day");
        spec("automations.billReminders", "notification", Permission.WRITE, "{daysBefore: number 1-14}", "propose a reminder task before every new bill is due");
        spec("memory.search", "orchestrator", Permission.READ, "{query}", "search personal facts the user told NOVA to remember (preferences, people, routines)");
    }

    private final CalendarService calendar;
    private final TaskService tasks;
    private final FinanceService finance;
    private final KnowledgeSearch knowledge;
    private final InsightsService insights;
    private final WellnessService wellness;
    private final app.nova.automations.application.NotificationService notifications;
    private final app.nova.automations.application.AutomationService automations;

    public Tools(CalendarService calendar, TaskService tasks, FinanceService finance, KnowledgeSearch knowledge,
                 InsightsService insights, WellnessService wellness, app.nova.automations.application.NotificationService notifications,
                 app.nova.automations.application.AutomationService automations) {
        this.notifications = notifications;
        this.automations = automations;
        this.calendar = calendar;
        this.tasks = tasks;
        this.finance = finance;
        this.knowledge = knowledge;
        this.insights = insights;
        this.wellness = wellness;
    }

    public static Optional<Spec> spec(String name) {
        return Optional.ofNullable(SPECS.get(name));
    }

    public static List<Spec> all() {
        return List.copyOf(SPECS.values());
    }

    /** READ tools run now; WRITE tools are validated and previewed only. */
    public Outcome run(Ctx ctx, String name, JsonNode args) {
        JsonNode a = args == null || !args.isObject() ? tools.jackson.databind.node.JsonNodeFactory.instance.objectNode() : args;
        return switch (name) {
            case "calendar.list" -> listEvents(ctx, a);
            case "calendar.freeSlots" -> freeSlots(ctx, a);
            case "calendar.conflicts" -> conflicts(ctx, a);
            case "calendar.createEvent" -> proposeEvent(ctx, a);
            case "tasks.list" -> listTasks(ctx, a);
            case "tasks.create" -> proposeTask(ctx, a);
            case "tasks.complete" -> proposeComplete(ctx, a);
            case "finance.summary" -> financeSummary(ctx, a);
            case "finance.bills" -> bills(ctx, a);
            case "finance.subscriptions" -> subscriptions(ctx);
            case "documents.search" -> searchDocuments(ctx, a);
            case "memory.search" -> searchMemory(ctx, a);
            case "insights.forecast" -> forecast(ctx);
            case "insights.anomalies" -> anomalies(ctx);
            case "insights.whatIf" -> whatIf(ctx, a);
            case "wellness.workload" -> workload(ctx, a);
            case "wellness.patterns" -> patterns(ctx);
            case "notifications.list" -> listNotifications(ctx);
            case "notifications.remind" -> proposeReminder(ctx, a);
            case "automations.list" -> listAutomations(ctx);
            case "automations.dailyBriefing" -> proposeBriefing(ctx, a);
            case "automations.billReminders" -> proposeBillReminders(ctx, a);
            default -> throw new ToolException("Unknown tool " + name + ".");
        };
    }

    /** Runs an approved WRITE with its stored arguments. The model is not involved. */
    public String execute(Ctx ctx, String name, JsonNode args) {
        return switch (name) {
            case "calendar.createEvent" -> {
                Instant start = Instant.parse(args.path("start").asString());
                Instant end = Instant.parse(args.path("end").asString());
                CalendarEvent e = calendar.create(ctx.userId(), new CalendarService.EventFields(args.path("title").asString(), null,
                        blankToNull(args.path("location").asString("")), start, end, false));
                yield "Added “" + e.getTitle() + "” to your calendar.";
            }
            case "tasks.create" -> {
                JsonNode due = args.path("dueAt");
                JsonNode prio = args.path("priority");
                Task t = tasks.create(ctx.userId(), new TaskService.TaskFields(args.path("title").asString(), null,
                        prio.isNumber() ? prio.asInt() : null, due.isString() ? Instant.parse(due.asString()) : null, false,
                        null, false, null, false, null, null));
                yield "Added the task “" + t.getTitle() + "”.";
            }
            case "tasks.complete" -> {
                Task t = tasks.complete(ctx.userId(), UUID.fromString(args.path("taskId").asString()));
                yield "Marked “" + t.getTitle() + "” as done.";
            }
            case "notifications.remind" -> {
                Instant at = Instant.parse(args.path("at").asString());
                Instant shown = notifications.notifyAt(ctx.userId(), "REMINDER", args.path("title").asString(), null, null, null, at);
                yield "Set a reminder for " + day(ctx, shown) + " " + time(ctx, shown) + (shown.equals(at) ? "." : " (after your quiet hours).");
            }
            case "automations.dailyBriefing" -> {
                var a = automations.create(ctx.userId(), new app.nova.automations.application.AutomationService.Definition("Daily briefing", "SCHEDULE", null,
                        LocalTime.parse(args.path("time").asString()), List.of(), "BRIEFING", Map.of(), "AUTO"), "AGENT");
                yield "Turned on a daily briefing at " + a.scheduleTime() + ". You can pause it on the Automations page.";
            }
            case "automations.billReminders" -> {
                int days = args.path("daysBefore").asInt();
                automations.create(ctx.userId(), new app.nova.automations.application.AutomationService.Definition("Bill reminder " + days + " days before",
                        "EVENT", "finance.bill_created", null, List.of(), "CREATE_TASK",
                        Map.of("title", "Pay {provider} bill ({amount})", "dueOffsetDays", -days, "priority", 2), "AUTO"), "AGENT");
                yield "Turned on bill reminders " + days + " days before each new bill is due.";
            }
            default -> throw new ToolException(name + " can't be approved.");
        };
    }

    // ---- calendar

    private Read listEvents(Ctx ctx, JsonNode a) {
        Range r = range(ctx, a, 31);
        List<CalendarEvent> events = calendar.range(ctx.userId(), r.from(), r.to());
        StringBuilder sb = new StringBuilder(count(events.size(), "event") + " " + r.label(ctx) + ".");
        events.stream().limit(MAX_LISTED).forEach(e -> sb.append("\n- ").append(eventLine(ctx, e)));
        more(sb, events.size());
        return new Read(sb.toString());
    }

    private Read freeSlots(Ctx ctx, JsonNode a) {
        Range r = range(ctx, a, 14);
        int min = intArg(a, "minMinutes", 15, 8 * 60, 30);
        var slots = calendar.availability(ctx.userId(), r.from(), r.to(), min, LocalTime.of(8, 0), LocalTime.of(21, 0));
        String hours = r.wholeDays() ? " (looking between 08:00 and 21:00)" : "";
        StringBuilder sb = new StringBuilder(slots.isEmpty()
                ? "No free slot of " + min + "+ minutes " + r.label(ctx) + hours + "."
                : count(slots.size(), "free slot") + " of " + min + "+ minutes " + r.label(ctx) + hours + ":");
        slots.stream().limit(MAX_LISTED).forEach(s -> sb.append("\n- ").append(day(ctx, s.start())).append(", ")
                .append(time(ctx, s.start())).append("–").append(time(ctx, s.end())).append(" (").append(s.minutes()).append(" min)"));
        more(sb, slots.size());
        return new Read(sb.toString());
    }

    private Read conflicts(Ctx ctx, JsonNode a) {
        Range r = range(ctx, a, 31);
        var list = calendar.conflicts(ctx.userId(), r.from(), r.to());
        StringBuilder sb = new StringBuilder(list.isEmpty() ? "No clashing events " + r.label(ctx) + "." : count(list.size(), "clash") + " " + r.label(ctx) + ":");
        list.stream().limit(MAX_LISTED).forEach(c -> sb.append("\n- “").append(c.first().getTitle()).append("” overlaps “")
                .append(c.second().getTitle()).append("” on ").append(day(ctx, c.overlapStart())).append(", ")
                .append(time(ctx, c.overlapStart())).append("–").append(time(ctx, c.overlapEnd())));
        more(sb, list.size());
        return new Read(sb.toString());
    }

    private Proposal proposeEvent(Ctx ctx, JsonNode a) {
        String title = str(a, "title", true, 200);
        When start = when(ctx, a, "start", true);
        if (start.dateOnly()) throw new ToolException("An event needs a start time, not just a date.");
        When endW = when(ctx, a, "end", false);
        Instant s = start.instant();
        Instant e = endW == null ? s.plus(Duration.ofHours(1)) : endW.dateOnly() ? null : endW.instant();
        if (e == null) throw new ToolException("An event needs an end time, not just a date.");
        if (!e.isAfter(s)) throw new ToolException("The event must end after it starts.");
        if (Duration.between(s, e).compareTo(Duration.ofHours(12)) > 0) throw new ToolException("Agents can only propose events of up to 12 hours.");
        String location = str(a, "location", false, 200);
        List<String> warnings = new ArrayList<>();
        if (ctx.goal() != null && DateHints.resolve(ctx.goal(), ctx.now().atZone(ctx.zone())).isEmpty()) {
            warnings.add("Your request didn't mention a date or time, so this one was guessed. Check it before approving.");
        }
        if (s.isBefore(ctx.now())) warnings.add("This time is in the past.");
        for (CalendarEvent other : calendar.range(ctx.userId(), s, e)) {
            if (!other.isAllDay() && other.getStartsAt().isBefore(e) && other.getEndsAt().isAfter(s)) {
                warnings.add("Overlaps “" + other.getTitle() + "” (" + time(ctx, other.getStartsAt()) + "–" + time(ctx, other.getEndsAt()) + ").");
            }
        }
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("title", title);
        args.put("start", s.toString());
        args.put("end", e.toString());
        if (location != null) args.put("location", location);
        String summary = "Add event “" + title + "” on " + day(ctx, s) + ", " + time(ctx, s) + "–" + time(ctx, e) + (location != null ? " at " + location : "");
        return new Proposal(args, summary, warnings);
    }

    // ---- tasks

    private Read listTasks(Ctx ctx, JsonNode a) {
        String status = str(a, "status", false, 10);
        boolean done = status != null && status.equalsIgnoreCase("DONE");
        if (status != null && !done && !status.equalsIgnoreCase("OPEN")) throw new ToolException("Task status must be OPEN or DONE.");
        When dueBefore = when(ctx, a, "dueBefore", false);
        Instant before = dueBefore == null ? null : dueBefore.dateOnly() ? dueBefore.date().plusDays(1).atStartOfDay(ctx.zone()).toInstant() : dueBefore.instant();
        List<Task> list = tasks.list(ctx.userId(), done ? Task.Status.DONE : null, before, null, null, true, null, PageRequest.of(0, 200)).getContent()
                .stream().filter(t -> done || t.getStatus() != Task.Status.DONE)
                .sorted(Comparator.comparing(Task::getDueAt, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Task::getPriority))
                .toList();
        StringBuilder sb = new StringBuilder(count(list.size(), done ? "completed task" : "open task")
                + (before != null ? " due before " + day(ctx, before) : "") + ".");
        list.stream().limit(MAX_LISTED).forEach(t -> {
            sb.append("\n- ").append(t.getTitle());
            List<String> bits = new ArrayList<>();
            if (t.getDueAt() != null) bits.add("due " + day(ctx, t.getDueAt()) + " " + time(ctx, t.getDueAt()) + (t.getDueAt().isBefore(ctx.now()) && !done ? ", overdue" : ""));
            if (t.getPriority() == 1) bits.add("high priority");
            if (t.getStatus() == Task.Status.IN_PROGRESS) bits.add("in progress");
            if (!bits.isEmpty()) sb.append(" (").append(String.join(", ", bits)).append(")");
        });
        more(sb, list.size());
        return new Read(sb.toString());
    }

    // ---- notifications and automations (in-app only: NOVA never sends email, SMS or push)

    private Read listNotifications(Ctx ctx) {
        var inbox = notifications.inbox(ctx.userId());
        StringBuilder sb = new StringBuilder(inbox.unread() + " unread notification(s)" + (inbox.heldForQuietHours() > 0 ? ", " + inbox.heldForQuietHours() + " held for quiet hours" : "") + ".");
        inbox.items().stream().limit(10).forEach(n -> sb.append("\n- ").append(n.read() ? "" : "[unread] ").append(n.title()).append(" (").append(day(ctx, n.deliveredAt())).append(")"));
        return new Read(sb.toString());
    }

    private Proposal proposeReminder(Ctx ctx, JsonNode a) {
        String title = str(a, "title", true, 200);
        When w = when(ctx, a, "at", true);
        LocalTime t = w.dateOnly() ? LocalTime.of(9, 0) : w.local().toLocalTime();
        Instant at = ZonedDateTime.of(w.date(), t, ctx.zone()).toInstant();
        List<String> warnings = new ArrayList<>();
        if (at.isBefore(ctx.now())) throw new ToolException("That time has already passed.");
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("title", title);
        args.put("at", at.toString());
        return new Proposal(args, "Remind you “" + title + "” on " + day(ctx, at) + " at " + time(ctx, at) + " (inside NOVA)", warnings);
    }

    private Read listAutomations(Ctx ctx) {
        var list = automations.list(ctx.userId());
        StringBuilder sb = new StringBuilder(count(list.size(), "automation") + ".");
        list.forEach(x -> sb.append("\n- ").append(x.name()).append(": ").append("ACTIVE".equals(x.status()) ? "on" : "paused"));
        return new Read(sb.toString());
    }

    private Proposal proposeBriefing(Ctx ctx, JsonNode a) {
        String raw = str(a, "time", true, 5);
        LocalTime t;
        try {
            t = LocalTime.parse(raw.length() == 4 ? "0" + raw : raw);
        } catch (java.time.format.DateTimeParseException e) {
            throw new ToolException("Give the time as HH:mm, for example 08:00.");
        }
        List<String> warnings = new ArrayList<>();
        if (automations.list(ctx.userId()).stream().anyMatch(x -> "BRIEFING".equals(x.actionType())))
            warnings.add("You already have a daily briefing automation.");
        return new Proposal(new LinkedHashMap<>(Map.of("time", t.toString())), "Turn on a daily briefing at " + t + " (it then runs by itself each day; you can pause it on the Automations page)", warnings);
    }

    private Proposal proposeBillReminders(Ctx ctx, JsonNode a) {
        int days = intArg(a, "daysBefore", 1, 14, 3);
        List<String> warnings = new ArrayList<>();
        if (automations.list(ctx.userId()).stream().anyMatch(x -> "finance.bill_created".equals(x.triggerEvent()) && "CREATE_TASK".equals(x.actionType())))
            warnings.add("You already have a bill reminder automation.");
        return new Proposal(new LinkedHashMap<>(Map.of("daysBefore", days)), "Add a reminder task " + days + " days before every new bill is due (it then runs by itself; you can pause it on the Automations page)", warnings);
    }

    private Proposal proposeTask(Ctx ctx, JsonNode a) {
        String title = str(a, "title", true, 200);
        When due = when(ctx, a, "dueAt", false);
        Instant dueAt = null;
        if (due != null) {
            // A date with no time (or midnight, which small models use for "no time") means the end of that day, as in the task box.
            LocalTime t = due.dateOnly() || due.local().toLocalTime().equals(LocalTime.MIDNIGHT) ? LocalTime.of(18, 0) : due.local().toLocalTime();
            dueAt = ZonedDateTime.of(due.date(), t, ctx.zone()).toInstant();
        }
        Integer priority = a.has("priority") && !a.path("priority").isNull() ? intArg(a, "priority", 1, 4, 3) : null;
        List<String> warnings = new ArrayList<>();
        // Small models fill in details nobody gave (measured: "renew my passport" got "due 31 Dec, priority 2").
        // Keep a due date or priority only if the request itself mentioned one.
        if (ctx.goal() != null) {
            if (dueAt != null && DateHints.resolve(ctx.goal(), ctx.now().atZone(ctx.zone())).isEmpty()) dueAt = null;
            if (priority != null && !PRIORITY_WORDS.matcher(ctx.goal()).find()) priority = null;
        }
        if (dueAt != null && dueAt.isBefore(ctx.now())) warnings.add("The due date is in the past.");
        var existing = tasks.list(ctx.userId(), null, null, null, null, false, title, PageRequest.of(0, 5)).getContent().stream()
                .filter(t -> t.getStatus() != Task.Status.DONE && t.getTitle().equalsIgnoreCase(title)).findFirst();
        existing.ifPresent(t -> warnings.add("You already have an open task called “" + t.getTitle() + "”."));
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("title", title);
        if (dueAt != null) args.put("dueAt", dueAt.toString());
        if (priority != null) args.put("priority", priority);
        String summary = "Add task “" + title + "”" + (dueAt != null ? ", due " + day(ctx, dueAt) + " " + time(ctx, dueAt) : "")
                + (priority != null && priority == 1 ? ", high priority" : "");
        return new Proposal(args, summary, warnings);
    }

    private Proposal proposeComplete(Ctx ctx, JsonNode a) {
        String title = str(a, "title", true, 200);
        List<Task> matches = tasks.list(ctx.userId(), null, null, null, null, false, title, PageRequest.of(0, 20)).getContent().stream()
                .filter(t -> t.getStatus() != Task.Status.DONE).toList();
        List<Task> exact = matches.stream().filter(t -> t.getTitle().equalsIgnoreCase(title)).toList();
        if (exact.size() == 1) matches = exact;
        if (matches.isEmpty()) throw new ToolException("No open task matches “" + title + "”.");
        if (matches.size() > 1) {
            throw new ToolException(matches.size() + " open tasks match “" + title + "”: "
                    + String.join(", ", matches.stream().limit(5).map(t -> "“" + t.getTitle() + "”").toList()) + ". Please be more specific.");
        }
        Task t = matches.getFirst();
        return new Proposal(Map.of("taskId", t.getId().toString(), "title", t.getTitle()), "Mark “" + t.getTitle() + "” as done", List.of());
    }

    // ---- finance (read-only)

    private Read financeSummary(Ctx ctx, JsonNode a) {
        String m = str(a, "month", false, 7);
        YearMonth month;
        try {
            month = m == null ? YearMonth.from(LocalDate.ofInstant(ctx.now(), ctx.zone())) : YearMonth.parse(m);
        } catch (DateTimeParseException e) {
            throw new ToolException("Month must look like 2026-12.");
        }
        var s = finance.summary(ctx.userId(), month);
        StringBuilder sb = new StringBuilder("Money for " + month.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) + " " + month.getYear()
                + ": income " + Inr.format(s.incomeMinor()) + ", spending " + Inr.format(s.expenseMinor()) + ", net " + Inr.format(s.netMinor()) + ".");
        if (!s.byCategory().isEmpty()) {
            sb.append("\nSpending by category:");
            s.byCategory().stream().limit(10).forEach(c -> sb.append("\n- ").append(c.category()).append(": ").append(Inr.format(c.spentMinor()))
                    .append(c.budgetMinor() != null ? " of " + Inr.format(c.budgetMinor()) + " budget" + (c.spentMinor() > c.budgetMinor() ? " (over budget)" : "") : ""));
        }
        if (s.billsDueCount() > 0) sb.append("\nBills due: ").append(s.billsDueCount()).append(", totalling ").append(Inr.format(s.billsDueMinor())).append(".");
        if (s.subscriptionsMonthlyMinor() > 0) sb.append("\nSubscriptions cost about ").append(Inr.format(s.subscriptionsMonthlyMinor())).append(" a month.");
        return new Read(sb.toString());
    }

    private Read bills(Ctx ctx, JsonNode a) {
        String st = str(a, "status", false, 10);
        Bill.Status status;
        try {
            status = st == null ? Bill.Status.DUE : Bill.Status.valueOf(st.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ToolException("Bill status must be DUE or PAID.");
        }
        List<Bill> list = finance.bills(ctx.userId(), status);
        LocalDate today = LocalDate.ofInstant(ctx.now(), ctx.zone());
        StringBuilder sb = new StringBuilder(count(list.size(), status == Bill.Status.DUE ? "unpaid bill" : "paid bill") + ".");
        list.stream().limit(MAX_LISTED).forEach(b -> sb.append("\n- ").append(b.getProvider()).append(": ").append(Inr.format(b.getAmountMinor()))
                .append(status == Bill.Status.DUE ? ", due " + dayOf(today, b.getDueOn()) + (b.getDueOn().isBefore(today) ? " (overdue)" : "")
                        : b.getPaidOn() != null ? ", paid " + dayOf(today, b.getPaidOn()) : ""));
        more(sb, list.size());
        return new Read(sb.toString());
    }

    private Read subscriptions(Ctx ctx) {
        List<Subscription> list = finance.subscriptions(ctx.userId()).stream().filter(s -> s.getStatus() == Subscription.Status.ACTIVE).toList();
        LocalDate today = LocalDate.ofInstant(ctx.now(), ctx.zone());
        StringBuilder sb = new StringBuilder(count(list.size(), "active subscription") + ".");
        list.stream().limit(MAX_LISTED).forEach(s -> sb.append("\n- ").append(s.getName()).append(": ").append(Inr.format(s.getAmountMinor()))
                .append(" ").append(s.getCadence().name().toLowerCase(Locale.ROOT)).append(s.getNextChargeOn() != null ? ", next charge " + dayOf(today, s.getNextChargeOn()) : ""));
        more(sb, list.size());
        return new Read(sb.toString());
    }

    // ---- predictive and wellness

    private Read forecast(Ctx ctx) {
        InsightViews.ForecastView f = insights.forecast(ctx.userId());
        String how = f.method() == InsightViews.Method.RULES ? " (simple projection from this month's daily rate)" : "";
        String month;
        try {
            month = YearMonth.parse(f.month()).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH));
        } catch (java.time.format.DateTimeParseException e) {
            month = "this month";
        }
        StringBuilder sb = new StringBuilder("Spending forecast for " + month
                + how + ": about " + Inr.format(f.forecastMinor()));
        if (f.highMinor() > f.lowMinor()) sb.append(" (likely between ").append(Inr.format(f.lowMinor())).append(" and ").append(Inr.format(f.highMinor())).append(")");
        sb.append(". Spent so far: ").append(Inr.format(f.spentMinor())).append(".");
        if (f.method() == InsightViews.Method.ML && f.backtestMape() != null) sb.append(" On past months this method was off by ").append(Math.round(f.backtestMape() * 100)).append("% on average.");
        return new Read(sb.toString());
    }

    private Read anomalies(Ctx ctx) {
        InsightViews.AnomalyReport r = insights.anomalies(ctx.userId());
        if (r.items().isEmpty()) {
            return new Read("No unusual expenses in the last 60 days." + (r.method() == InsightViews.Method.RULES ? " " + r.note() : ""));
        }
        StringBuilder sb = new StringBuilder(count(r.items().size(), "unusual expense") + " in the last 60 days"
                + (r.method() == InsightViews.Method.RULES ? " (simple rule: at least 3× the usual amount for the category)" : "") + ":");
        r.items().stream().limit(MAX_LISTED).forEach(x -> sb.append("\n- ").append(x.date().format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)))
                .append(", ").append(x.description()).append(": ").append(x.why()));
        more(sb, r.items().size());
        return new Read(sb.toString());
    }

    private Read whatIf(Ctx ctx, JsonNode a) {
        String category = str(a, "category", true, 40);
        JsonNode v = a.path("changePercent");
        int pct;
        if (v.isNumber() && Math.abs(v.asDouble()) <= 1000) pct = (int) Math.round(v.asDouble());
        else if (v.isString() && v.asString().strip().replace("%", "").matches("[+-]?\\d{1,3}")) pct = Integer.parseInt(v.asString().strip().replace("%", "").replace("+", ""));
        else throw new ToolException("“changePercent” must be a number such as -20.");
        try {
            InsightViews.WhatIf w = insights.whatIf(ctx.userId(), category, pct);
            long m = w.monthlyDifferenceMinor();
            String direction = m < 0 ? "save about " + Inr.format(-m) + " a month (" + Inr.format(-w.yearlyDifferenceMinor()) + " a year)"
                    : m > 0 ? "spend about " + Inr.format(m) + " more a month (" + Inr.format(w.yearlyDifferenceMinor()) + " a year)" : "change nothing";
            return new Read("You spent on average " + Inr.format(w.averageMonthlyMinor()) + " a month on " + w.category()
                    + " (averaged over " + count(w.months(), "complete month") + " with spending, out of the last 3). Changing that by " + (pct > 0 ? "+" : "") + pct + "% would " + direction + ".");
        } catch (IllegalArgumentException e) {
            throw new ToolException(e.getMessage());
        }
    }

    private Read workload(Ctx ctx, JsonNode a) {
        When from = when(ctx, a, "from", false);
        When to = when(ctx, a, "to", false);
        try {
            InsightViews.Workload w = wellness.workload(ctx.userId(), from == null ? null : from.date(), to == null ? null : to.date());
            StringBuilder sb = new StringBuilder("Workload " + day(ctx, w.from().atStartOfDay(ctx.zone()).toInstant()) + " to "
                    + day(ctx, w.to().atStartOfDay(ctx.zone()).toInstant()) + ". " + w.note());
            if (w.overdueTasks() > 0) sb.append(" ").append(count(w.overdueTasks(), "task")).append(" overdue.");
            for (InsightViews.WorkloadDay d : w.days()) {
                if (d.tasksDue() == 0 && d.eventMinutes() == 0 && !d.overloaded()) continue;
                sb.append("\n- ").append(day(ctx, d.date().atStartOfDay(ctx.zone()).toInstant())).append(": ")
                        .append(count(d.tasksDue(), "task")).append(" due (").append(d.estimatedTaskMinutes()).append(" min estimated), ")
                        .append(d.eventMinutes()).append(" min of events, ").append(d.freeMinutes()).append(" min free")
                        .append(d.lateEvents() > 0 ? ", " + count(d.lateEvents(), "late event") : "").append(d.overloaded() ? " (overloaded)" : "");
            }
            return new Read(sb.toString());
        } catch (IllegalArgumentException e) {
            throw new ToolException(e.getMessage());
        }
    }

    private Read patterns(Ctx ctx) {
        InsightViews.Patterns p = wellness.patterns(ctx.userId());
        return new Read(p.note() + " (" + count(p.completedLast90Days(), "task") + " completed in the last 90 days.)");
    }

    // ---- knowledge

    private Read searchDocuments(Ctx ctx, JsonNode a) {
        String q = str(a, "query", true, 300);
        var hits = knowledge.documents(ctx.userId(), q, 3);
        if (hits.isEmpty()) return new Read("No document matched “" + q + "”.");
        StringBuilder sb = new StringBuilder(count(hits.size(), "matching excerpt") + " from your documents:");
        for (int i = 0; i < hits.size(); i++) {
            var h = hits.get(i);
            String text = h.text().replaceAll("\\s+", " ").strip();
            sb.append("\n[").append(i + 1).append("] ").append(h.filename()).append(": ").append(text.length() > 500 ? text.substring(0, 500) + "…" : text);
        }
        return new Read(sb.toString());
    }

    private Read searchMemory(Ctx ctx, JsonNode a) {
        String q = str(a, "query", true, 300);
        List<MemoryItem> items = knowledge.memories(ctx.userId(), q, 5);
        if (items.isEmpty()) return new Read("Nothing in your memory yet.");
        StringBuilder sb = new StringBuilder("From your memory:");
        items.stream().limit(10).forEach(m -> sb.append("\n- ").append(m.getContent()));
        return new Read(sb.toString());
    }

    // ---- argument helpers

    record When(LocalDateTime local, boolean dateOnly, ZoneId zone) {
        LocalDate date() { return local.toLocalDate(); }
        Instant instant() { return local.atZone(zone).toInstant(); }
    }

    record Range(Instant from, Instant to, LocalDateTime fromLocal, LocalDateTime toLocal) {
        boolean wholeDays() {
            return fromLocal.toLocalTime().equals(LocalTime.MIDNIGHT) && toLocal.toLocalTime().equals(LocalTime.MIDNIGHT);
        }

        String label(Ctx ctx) {
            LocalDate a = fromLocal.toLocalDate();
            LocalDate b = toLocal.minusNanos(1).toLocalDate();
            boolean wholeDays = fromLocal.toLocalTime().equals(LocalTime.MIDNIGHT) && toLocal.toLocalTime().equals(LocalTime.MIDNIGHT);
            if (a.equals(b)) {
                return "on " + DAY.format(a) + (wholeDays ? "" : " between " + TIME.format(fromLocal) + " and " + TIME.format(toLocal));
            }
            return "from " + DAY.format(a) + " to " + DAY.format(b);
        }
    }

    /** A from/to range; a date-only "to" includes that whole day. */
    private Range range(Ctx ctx, JsonNode a, int maxDays) {
        When f = when(ctx, a, "from", true);
        When t = when(ctx, a, "to", false);
        LocalDateTime from = f.dateOnly() ? f.date().atStartOfDay() : f.local();
        LocalDateTime to;
        if (t == null) to = f.date().plusDays(1).atStartOfDay();
        else if (t.dateOnly() || t.local().toLocalTime().equals(LocalTime.of(23, 59))) to = t.date().plusDays(1).atStartOfDay();
        else to = t.local();
        if (!to.isAfter(from)) throw new ToolException("The end of the range must be after its start.");
        if (Duration.between(from, to).toDays() > maxDays) throw new ToolException("Ranges can be at most " + maxDays + " days.");
        return new Range(from.atZone(ctx.zone()).toInstant(), to.atZone(ctx.zone()).toInstant(), from, to);
    }

    /** Parses "2026-12-22" or "2026-12-22T15:00" in the user's timezone. A trailing offset is ignored: the user's clock is meant. */
    private When when(Ctx ctx, JsonNode a, String key, boolean required) {
        String raw = str(a, key, required, 40);
        if (raw == null) return null;
        var m = LOCAL_DATE_TIME.matcher(raw);
        if (!m.matches()) throw new ToolException("“" + raw + "” isn't a date like 2026-12-22 or 2026-12-22T15:00.");
        try {
            LocalDate d = LocalDate.parse(m.group(1));
            if (d.getYear() < 2000 || d.getYear() > 2100) throw new ToolException("“" + raw + "” is out of range.");
            return m.group(2) == null ? new When(d.atStartOfDay(), true, ctx.zone())
                    : new When(LocalDateTime.of(d, LocalTime.parse(m.group(2))), false, ctx.zone());
        } catch (DateTimeParseException e) {
            throw new ToolException("“" + raw + "” isn't a real date.");
        }
    }

    private static String str(JsonNode a, String key, boolean required, int max) {
        JsonNode v = a.path(key);
        String s = v.isString() ? v.asString().strip() : v.isNumber() ? v.asString() : null;
        if (s == null || s.isEmpty()) {
            if (required) throw new ToolException("Missing “" + key + "”.");
            return null;
        }
        if (s.length() > max) throw new ToolException("“" + key + "” is too long (at most " + max + " characters).");
        if (s.chars().anyMatch(c -> c < 0x20 && c != '\t')) throw new ToolException("“" + key + "” contains control characters.");
        return s;
    }

    private static int intArg(JsonNode a, String key, int min, int max, int dflt) {
        JsonNode v = a.path(key);
        if (v.isMissingNode() || v.isNull()) return dflt;
        int n;
        if (v.isNumber()) n = v.asInt();
        else if (v.isString() && v.asString().strip().matches("\\d{1,6}")) n = Integer.parseInt(v.asString().strip());
        else throw new ToolException("“" + key + "” must be a number.");
        if (n < min || n > max) throw new ToolException("“" + key + "” must be between " + min + " and " + max + ".");
        return n;
    }

    // ---- formatting

    private static String eventLine(Ctx ctx, CalendarEvent e) {
        String when = e.isAllDay() ? day(ctx, e.getStartsAt()) + ", all day" : day(ctx, e.getStartsAt()) + ", " + time(ctx, e.getStartsAt()) + "–" + time(ctx, e.getEndsAt());
        return when + ": " + e.getTitle() + (e.getLocation() != null ? " (" + e.getLocation() + ")" : "");
    }

    static String day(Ctx ctx, Instant i) {
        LocalDate d = LocalDate.ofInstant(i, ctx.zone());
        return dayOf(LocalDate.ofInstant(ctx.now(), ctx.zone()), d);
    }

    private static String dayOf(LocalDate today, LocalDate d) {
        return (d.getYear() == today.getYear() ? DAY : DAY_YEAR).format(d);
    }

    static String time(Ctx ctx, Instant i) {
        return TIME.format(i.atZone(ctx.zone()));
    }

    private static String count(int n, String noun) {
        return (n == 0 ? "No" : String.valueOf(n)) + " " + noun + (n == 1 ? "" : noun.endsWith("sh") ? "es" : "s");
    }

    private static void more(StringBuilder sb, int total) {
        if (total > MAX_LISTED) sb.append("\n…and ").append(total - MAX_LISTED).append(" more.");
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
