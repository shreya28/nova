package app.nova.insights.application;

import app.nova.calendar.application.CalendarService;
import app.nova.calendar.domain.CalendarEvent;
import app.nova.identity.application.UserService;
import app.nova.shared.error.ApiException;
import app.nova.tasks.application.TaskService;
import app.nova.tasks.domain.Task;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Suggests when to work on open tasks: free gaps in the calendar today and the next two days, sized to each
 * task's estimate, placed before its due date and, where possible, in the part of the day the user usually gets
 * things done. Nothing is booked until the user accepts a suggestion.
 */
@Service
public class SchedulingService {

    static final LocalTime WORK_START = LocalTime.of(9, 0);
    static final LocalTime WORK_END = LocalTime.of(19, 0);
    static final int DEFAULT_MINUTES = 30;
    static final String FOCUS_PREFIX = "Focus: ";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);

    public record Suggestion(UUID taskId, String title, Instant start, Instant end, int minutes, String reason) {}

    public record Suggestions(List<Suggestion> items, String preferredPartOfDay, String note) {}

    private final TaskService tasks;
    private final CalendarService calendar;
    private final WellnessService wellness;
    private final UserService users;
    private final Clock clock;

    public SchedulingService(TaskService tasks, CalendarService calendar, WellnessService wellness, UserService users, Clock clock) {
        this.tasks = tasks;
        this.calendar = calendar;
        this.wellness = wellness;
        this.users = users;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Suggestions suggest(UUID userId) {
        ZoneId zone = users.zoneOf(userId);
        Instant now = clock.instant();
        Instant from = roundUp(now);
        Instant to = now.atZone(zone).toLocalDate().plusDays(3).atStartOfDay(zone).toInstant();

        Set<String> alreadyBooked = new HashSet<>();
        for (CalendarEvent e : calendar.range(userId, now, to.plus(Duration.ofDays(7))))
            if (e.getTitle().startsWith(FOCUS_PREFIX)) alreadyBooked.add(e.getTitle());

        List<Task> open = new ArrayList<>();
        for (Task.Status st : List.of(Task.Status.TODO, Task.Status.IN_PROGRESS))
            open.addAll(tasks.list(userId, st, null, null, null, true, null, PageRequest.of(0, 100, Sort.by("dueAt"))).getContent());
        open.removeIf(t -> alreadyBooked.contains(focusTitle(t.getTitle())) || (t.getDueAt() != null && t.getDueAt().isBefore(now)));
        open.sort(Comparator.comparing(Task::getDueAt, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Task::getPriority));

        String preferred = null;
        var p = wellness.patterns(userId);
        if (p.completedLast90Days() >= 5) preferred = p.busiestPartOfDay();

        List<CalendarService.Slot> free = new ArrayList<>(calendar.availability(userId, from, to, 15, WORK_START, WORK_END));
        List<Suggestion> out = new ArrayList<>();
        for (Task t : open) {
            if (out.size() >= 5) break;
            int minutes = t.getEstimatedMinutes() == null ? DEFAULT_MINUTES : Math.clamp(t.getEstimatedMinutes(), 15, 180);
            int idx = pick(free, minutes, t.getDueAt(), preferred, zone);
            if (idx < 0) continue;
            CalendarService.Slot s = free.get(idx);
            Instant end = s.start().plus(Duration.ofMinutes(minutes));
            free.set(idx, new CalendarService.Slot(end, s.end()));
            if (!free.get(idx).end().isAfter(free.get(idx).start())) free.remove(idx);
            List<String> why = new ArrayList<>();
            if (t.getDueAt() != null) why.add("due " + DAY.format(t.getDueAt().atZone(zone)));
            why.add(minutes + " min" + (t.getEstimatedMinutes() == null ? " (no estimate yet, so 30)" : " (your estimate)"));
            if (preferred != null && preferred.equals(WellnessService.partOfDay(s.start().atZone(zone).toLocalTime())))
                why.add("you usually get things done in the " + preferred.toLowerCase(Locale.ROOT));
            out.add(new Suggestion(t.getId(), t.getTitle(), s.start(), end, minutes, capitalise(String.join("; ", why)) + "."));
        }
        String note = open.isEmpty() ? "No open tasks to schedule." : out.isEmpty() ? "No free time long enough today or in the next two days (9 am to 7 pm)."
                : "Free time between 9 am and 7 pm, today and the next two days. Nothing is booked until you accept.";
        return new Suggestions(out, preferred, note);
    }

    /** Books a suggestion as a calendar block, after checking the time is still free. */
    @Transactional
    public CalendarEvent accept(UUID userId, UUID taskId, Instant start, Instant end) {
        Task t = tasks.get(userId, taskId);
        if (!end.isAfter(start) || Duration.between(start, end).toMinutes() > 240) throw ApiException.badRequest("Choose a block of up to 4 hours.");
        if (start.isBefore(clock.instant().minus(Duration.ofMinutes(5)))) throw ApiException.badRequest("That time has already passed.");
        boolean clash = calendar.range(userId, start, end).stream().anyMatch(e -> !e.isAllDay() && e.getStartsAt().isBefore(end) && e.getEndsAt().isAfter(start));
        if (clash) throw ApiException.conflict("Something else is now on your calendar at that time. Refresh the suggestions.");
        return calendar.create(userId, new CalendarService.EventFields(focusTitle(t.getTitle()), "Time set aside for this task.", null, start, end, false));
    }

    static String focusTitle(String taskTitle) {
        String s = FOCUS_PREFIX + taskTitle;
        return s.length() > 200 ? s.substring(0, 199) + "…" : s;
    }

    private static int pick(List<CalendarService.Slot> free, int minutes, Instant due, String preferred, ZoneId zone) {
        int fallback = -1;
        for (int i = 0; i < free.size(); i++) {
            CalendarService.Slot s = free.get(i);
            Instant end = s.start().plus(Duration.ofMinutes(minutes));
            if (end.isAfter(s.end()) || (due != null && end.isAfter(due))) continue;
            if (preferred == null || preferred.equals(WellnessService.partOfDay(s.start().atZone(zone).toLocalTime()))) return i;
            if (fallback < 0) fallback = i;
        }
        return fallback;
    }

    private static Instant roundUp(Instant t) {
        Instant m = t.truncatedTo(ChronoUnit.MINUTES);
        long rem = m.getEpochSecond() / 60 % 15;
        return rem == 0 && m.equals(t) ? m : m.plus(Duration.ofMinutes(15 - rem));
    }

    private static String capitalise(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
