package app.nova.insights.application;

import app.nova.calendar.application.CalendarService;
import app.nova.calendar.domain.CalendarEvent;
import app.nova.identity.application.UserService;
import app.nova.insights.application.InsightViews.Patterns;
import app.nova.insights.application.InsightViews.Workload;
import app.nova.insights.application.InsightViews.WorkloadDay;
import app.nova.tasks.application.TaskService;
import app.nova.tasks.domain.Task;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

/**
 * Workload balance and routine patterns. Plain, explainable arithmetic on the user's own tasks and calendar:
 * no model, so nothing here is presented as a prediction.
 */
@Service
public class WellnessService {

    public static final LocalTime DAY_START = LocalTime.of(8, 0);
    public static final LocalTime DAY_END = LocalTime.of(21, 0);
    public static final int MAX_DAYS = 31;
    static final int MIN_COMPLETIONS_FOR_PATTERNS = 10;
    static final int LONG_EVENT_DAY_MINUTES = 8 * 60;

    private final TaskService tasks;
    private final CalendarService calendar;
    private final UserService users;
    private final Clock clock;

    public WellnessService(TaskService tasks, CalendarService calendar, UserService users, Clock clock) {
        this.tasks = tasks;
        this.calendar = calendar;
        this.users = users;
        this.clock = clock;
    }

    public Workload workload(UUID userId, LocalDate from, LocalDate to) {
        ZoneId zone = users.zoneOf(userId);
        LocalDate today = LocalDate.now(clock.withZone(zone));
        if (from == null) from = today;
        if (to == null) to = from.plusDays(6);
        if (to.isBefore(from)) throw new IllegalArgumentException("The end date must be on or after the start date.");
        if (ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) throw new IllegalArgumentException("Workload covers up to " + MAX_DAYS + " days at a time.");

        Instant start = from.atStartOfDay(zone).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(zone).toInstant();
        // Only tasks due inside the window (at most 31 days), so old tasks can't crowd them out of the page.
        List<Task> open = tasks.list(userId, null, end, start, null, false, null, PageRequest.of(0, 5000, Sort.by("dueAt"))).getContent()
                .stream().filter(t -> t.getStatus() != Task.Status.DONE && t.getDueAt() != null).toList();
        List<CalendarEvent> events = calendar.range(userId, start, end).stream().filter(e -> !e.isAllDay()).toList();
        var slots = calendar.availability(userId, start, end, 15, DAY_START, DAY_END);

        Instant now = clock.instant();
        int overdue = (int) tasks.countOpenDueBefore(userId, now);
        List<WorkloadDay> days = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            Instant ds = d.atStartOfDay(zone).toInstant();
            Instant de = d.plusDays(1).atStartOfDay(zone).toInstant();
            int due = 0, minutes = 0, unestimated = 0;
            for (Task t : open) {
                if (!t.getDueAt().isBefore(ds) && t.getDueAt().isBefore(de)) {
                    due++;
                    if (t.getEstimatedMinutes() == null) unestimated++; else minutes += t.getEstimatedMinutes();
                }
            }
            int late = 0;
            List<Instant[]> parts = new ArrayList<>();
            for (CalendarEvent e : events) {
                Instant s = e.getStartsAt().isAfter(ds) ? e.getStartsAt() : ds;
                Instant f = e.getEndsAt().isBefore(de) ? e.getEndsAt() : de;
                if (f.isAfter(s)) {
                    parts.add(new Instant[] {s, f});
                    if (ZonedDateTime.ofInstant(f, zone).toLocalTime().isAfter(DAY_END) || !f.isBefore(de)) late++;
                }
            }
            int eventMinutes = mergedMinutes(parts); // overlapping meetings count once
            // Today, only the time still ahead can be free.
            Instant freeFrom = now.isAfter(ds) ? now : ds;
            int free = 0;
            for (var slot : slots) {
                Instant s = slot.start().isAfter(freeFrom) ? slot.start() : freeFrom;
                Instant f = slot.end().isBefore(de) ? slot.end() : de;
                if (f.isAfter(s)) free += (int) Duration.between(s, f).toMinutes();
            }
            boolean overloaded = minutes > free || eventMinutes > LONG_EVENT_DAY_MINUTES;
            days.add(new WorkloadDay(d, due, minutes, unestimated, eventMinutes, free, late, overloaded));
        }
        long heavy = days.stream().filter(WorkloadDay::overloaded).count();
        int unest = days.stream().mapToInt(WorkloadDay::unestimatedTasks).sum();
        String note = (heavy == 0 ? "No day looks overloaded." : heavy + (heavy == 1 ? " day looks" : " days look")
                + " overloaded: estimated task time is more than the free time between 08:00 and 21:00, or there are 8+ hours of events.")
                + (unest > 0 ? " " + unest + (unest == 1 ? " task has" : " tasks have") + " no time estimate, so the real load may be higher." : "");
        return new Workload(from, to, days, overdue, note);
    }

    /** Total minutes covered by a set of intervals, counting overlaps once. */
    static int mergedMinutes(List<Instant[]> parts) {
        parts.sort((a, b) -> a[0].compareTo(b[0]));
        long total = 0;
        Instant curStart = null, curEnd = null;
        for (Instant[] p : parts) {
            if (curEnd == null || p[0].isAfter(curEnd)) {
                if (curEnd != null) total += Duration.between(curStart, curEnd).toMinutes();
                curStart = p[0];
                curEnd = p[1];
            } else if (p[1].isAfter(curEnd)) {
                curEnd = p[1];
            }
        }
        if (curEnd != null) total += Duration.between(curStart, curEnd).toMinutes();
        return (int) total;
    }

    public Patterns patterns(UUID userId) {
        ZoneId zone = users.zoneOf(userId);
        Instant since = clock.instant().minus(Duration.ofDays(90));
        List<Task> done = tasks.completedSince(userId, since).stream().filter(t -> t.getStatus() == Task.Status.DONE).toList();

        Map<String, Integer> byWeekday = new LinkedHashMap<>();
        for (DayOfWeek d : DayOfWeek.values()) byWeekday.put(d.getDisplayName(TextStyle.FULL, Locale.ENGLISH), 0);
        Map<String, Integer> byPart = new LinkedHashMap<>();
        for (String p : List.of("Morning", "Afternoon", "Evening", "Night")) byPart.put(p, 0);
        int withDue = 0, onTime = 0;
        for (Task t : done) {
            ZonedDateTime at = t.getCompletedAt().atZone(zone);
            byWeekday.merge(at.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH), 1, Integer::sum);
            byPart.merge(partOfDay(at.toLocalTime()), 1, Integer::sum);
            if (t.getDueAt() != null) {
                withDue++;
                if (!t.getCompletedAt().isAfter(t.getDueAt())) onTime++;
            }
        }
        Double onTimeRate = withDue == 0 ? null : Math.round(1000.0 * onTime / withDue) / 1000.0;
        if (done.size() < MIN_COMPLETIONS_FOR_PATTERNS) {
            return new Patterns(done.size(), byWeekday, byPart, onTimeRate, withDue, null, null,
                    "Needs at least " + MIN_COMPLETIONS_FOR_PATTERNS + " tasks completed in the last 90 days to describe a routine; has " + done.size() + ".");
        }
        String day = top(byWeekday), part = top(byPart);
        String note = "You complete the most tasks on " + day + "s and in the " + part.toLowerCase(Locale.ROOT) + "."
                + (onTimeRate == null ? "" : " " + Math.round(onTimeRate * 100) + "% of tasks with a due date were done on time.");
        return new Patterns(done.size(), byWeekday, byPart, onTimeRate, withDue, day, part, note);
    }

    static String partOfDay(LocalTime t) {
        int h = t.getHour();
        if (h >= 5 && h < 12) return "Morning";
        if (h >= 12 && h < 17) return "Afternoon";
        if (h >= 17 && h < 21) return "Evening";
        return "Night";
    }

    private static String top(Map<String, Integer> counts) {
        return counts.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
    }
}
