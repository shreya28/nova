package app.nova.automations.application;

import app.nova.calendar.application.CalendarService;
import app.nova.calendar.domain.CalendarEvent;
import app.nova.finance.application.FinanceService;
import app.nova.finance.domain.Bill;
import app.nova.identity.application.UserService;
import app.nova.insights.application.InsightViews;
import app.nova.insights.application.InsightsService;
import app.nova.insights.application.WellnessService;
import app.nova.pipelines.application.PipelineService;
import app.nova.tasks.application.TaskService;
import app.nova.tasks.domain.Task;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * The daily briefing: today's events, tasks due, bills coming up, workload, the spending forecast and anything waiting
 * for review. Built from the user's own data with plain rules (no AI), so it is private and always the same for the
 * same data. Stored per day so it reads the same all day unless the user refreshes it.
 */
@Service
public class BriefingService {

    private static final Logger log = LoggerFactory.getLogger(BriefingService.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
    private static final int MAX_ITEMS = 8;

    public record EventItem(UUID id, String title, Instant startsAt, Instant endsAt, boolean allDay) {}

    public record TaskItem(UUID id, String title, int priority, Instant dueAt, boolean overdue) {}

    public record BillItem(UUID id, String provider, long amountMinor, LocalDate dueOn, boolean overdue) {}

    public record ForecastItem(String month, long spentMinor, long forecastMinor, long lowMinor, long highMinor, String method) {}

    public record Briefing(LocalDate date, Instant generatedAt, List<String> highlights, List<EventItem> events, List<TaskItem> tasks,
                           long overdueTasks, List<BillItem> bills, Integer freeMinutesToday, boolean overloadedToday, ForecastItem forecast,
                           long reviewItems) {}

    private final CalendarService calendar;
    private final TaskService tasks;
    private final FinanceService finance;
    private final WellnessService wellness;
    private final InsightsService insights;
    private final PipelineService pipelines;
    private final UserService users;
    private final app.nova.automations.infrastructure.NotificationStore store;
    private final JsonMapper json;
    private final Clock clock;
    private final org.springframework.transaction.support.TransactionTemplate isolated;

    public BriefingService(CalendarService calendar, TaskService tasks, FinanceService finance, WellnessService wellness, InsightsService insights,
                           PipelineService pipelines, UserService users, app.nova.automations.infrastructure.NotificationStore store, JsonMapper json,
                           Clock clock, org.springframework.transaction.PlatformTransactionManager txManager) {
        // Optional parts (workload, forecast) run in their own read-only transaction, so a failure there can't
        // mark the caller's transaction rollback-only; the briefing is simply made without them.
        this.isolated = new org.springframework.transaction.support.TransactionTemplate(txManager);
        this.isolated.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.isolated.setReadOnly(true);
        this.calendar = calendar;
        this.tasks = tasks;
        this.finance = finance;
        this.wellness = wellness;
        this.insights = insights;
        this.pipelines = pipelines;
        this.users = users;
        this.store = store;
        this.json = json;
        this.clock = clock;
    }

    /** Today's briefing: the stored one, or a fresh one when there is none yet or {@code refresh} is set. */
    public Briefing today(UUID userId, boolean refresh) {
        ZoneId zone = users.zoneOf(userId);
        LocalDate today = LocalDate.now(clock.withZone(zone));
        if (!refresh) {
            var stored = store.briefing(userId, today);
            if (stored.isPresent()) return json.readValue(stored.get(), Briefing.class);
        }
        Briefing b = build(userId, today, zone);
        store.saveBriefing(userId, today, json.writeValueAsString(b), clock.instant());
        return b;
    }

    Briefing build(UUID userId, LocalDate today, ZoneId zone) {
        Instant now = clock.instant();
        Instant dayStart = today.atStartOfDay(zone).toInstant();
        Instant dayEnd = today.plusDays(1).atStartOfDay(zone).toInstant();

        List<EventItem> events = calendar.range(userId, dayStart, dayEnd).stream()
                .sorted(java.util.Comparator.comparing(CalendarEvent::getStartsAt)).limit(MAX_ITEMS)
                .map(e -> new EventItem(e.getId(), e.getTitle(), e.getStartsAt(), e.getEndsAt(), e.isAllDay())).toList();

        List<TaskItem> due = new ArrayList<>();
        for (Task.Status st : List.of(Task.Status.TODO, Task.Status.IN_PROGRESS)) {
            for (Task t : tasks.list(userId, st, dayEnd, null, null, false, null, PageRequest.of(0, 50, Sort.by("dueAt"))).getContent()) {
                due.add(new TaskItem(t.getId(), t.getTitle(), t.getPriority(), t.getDueAt(), t.getDueAt() != null && t.getDueAt().isBefore(dayStart)));
            }
        }
        due.sort(java.util.Comparator.comparing(TaskItem::dueAt, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
        long overdue = tasks.countOpenDueBefore(userId, dayStart);
        List<TaskItem> taskItems = due.stream().limit(MAX_ITEMS).toList();

        List<BillItem> bills = finance.bills(userId, Bill.Status.DUE).stream().filter(b -> !b.getDueOn().isAfter(today.plusDays(7)))
                .limit(MAX_ITEMS).map(b -> new BillItem(b.getId(), b.getProvider(), b.getAmountMinor(), b.getDueOn(), b.getDueOn().isBefore(today))).toList();

        Integer free = null;
        boolean overloaded = false;
        try {
            var w = isolated.execute(s -> wellness.workload(userId, today, today));
            if (!w.days().isEmpty()) {
                free = w.days().getFirst().freeMinutes();
                overloaded = w.days().getFirst().overloaded();
            }
        } catch (RuntimeException e) {
            log.warn("Briefing workload unavailable: {}", e.getClass().getSimpleName());
        }

        ForecastItem forecast = null;
        try {
            InsightViews.ForecastView f = isolated.execute(s -> insights.forecast(userId));
            if (f.spentMinor() > 0) forecast = new ForecastItem(f.month(), f.spentMinor(), f.forecastMinor(), f.lowMinor(), f.highMinor(), f.method().name());
        } catch (RuntimeException e) {
            log.warn("Briefing forecast unavailable: {}", e.getClass().getSimpleName());
        }

        long review = pipelines.issues(userId, null).size();

        List<String> highlights = new ArrayList<>();
        String weekday = today.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
        if (events.isEmpty()) highlights.add("No events on your calendar today (" + weekday + ").");
        else {
            EventItem next = events.stream().filter(e -> !e.allDay() && e.endsAt().isAfter(now)).findFirst().orElse(null);
            highlights.add(events.size() + (events.size() == 1 ? " event" : " events") + " today"
                    + (next == null ? "." : "; next: " + next.title() + " at " + TIME.format(next.startsAt().atZone(zone)) + "."));
        }
        long dueToday = taskItems.stream().filter(t -> !t.overdue() && t.dueAt() != null).count();
        if (dueToday > 0 || overdue > 0)
            highlights.add(dueToday + (dueToday == 1 ? " task" : " tasks") + " due today" + (overdue > 0 ? " and " + overdue + " overdue." : "."));
        if (overloaded) highlights.add("Today looks overloaded: the work due needs more time than you have free.");
        else if (free != null && free > 0) highlights.add("About " + hours(free) + " free today between 8 am and 9 pm.");
        long billsSoon = bills.stream().filter(b -> !b.overdue()).count();
        long billsLate = bills.size() - billsSoon;
        if (billsLate > 0) highlights.add(billsLate + (billsLate == 1 ? " bill is" : " bills are") + " past the due date.");
        if (billsSoon > 0) highlights.add(billsSoon + (billsSoon == 1 ? " bill is" : " bills are") + " due in the next 7 days.");
        if (review > 0) highlights.add(review + (review == 1 ? " bill from a document needs" : " bills from documents need") + " your review.");
        return new Briefing(today, now, highlights, events, taskItems, overdue, bills, free, overloaded, forecast, review);
    }

    private static String hours(int minutes) {
        if (minutes < 60) return minutes + " minutes";
        int h = minutes / 60;
        int m = minutes % 60;
        return h + (h == 1 ? " hour" : " hours") + (m >= 15 ? " " + m + " minutes" : "");
    }
}
