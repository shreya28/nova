package app.nova.calendar.application;

import app.nova.calendar.domain.CalendarEvent;
import app.nova.calendar.infrastructure.CalendarEventRepository;
import app.nova.identity.application.UserService;
import app.nova.shared.Ids;
import app.nova.shared.error.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import app.nova.shared.events.EventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CalendarService {

    static final Duration MAX_RANGE = Duration.ofDays(92);

    private final CalendarEventRepository calendarEvents;
    private final UserService users;
    private final Clock clock;
    private final EventPublisher events;

    public CalendarService(CalendarEventRepository calendarEvents, UserService users, Clock clock, EventPublisher events) {
        this.events = events;
        this.calendarEvents = calendarEvents;
        this.users = users;
        this.clock = clock;
    }

    public record EventFields(String title, String description, String location, Instant startsAt, Instant endsAt, Boolean allDay) {}

    public record Conflict(CalendarEvent first, CalendarEvent second, Instant overlapStart, Instant overlapEnd) {}

    public record Slot(Instant start, Instant end) {
        public long minutes() { return Duration.between(start, end).toMinutes(); }
    }

    @Transactional
    public CalendarEvent create(UUID userId, EventFields f) {
        validateTimes(f.startsAt(), f.endsAt());
        Instant now = clock.instant();
        CalendarEvent e = new CalendarEvent(Ids.newId(clock), userId, f.title().trim(), f.startsAt(), f.endsAt(), now);
        e.setDescription(blankToNull(f.description()));
        e.setLocation(blankToNull(f.location()));
        e.setAllDay(Boolean.TRUE.equals(f.allDay()));
        CalendarEvent saved = calendarEvents.save(e);
        events.publish(userId, "calendar_event", saved.getId(), "calendar.event_created", java.util.Map.of("allDay", saved.isAllDay()));
        return saved;
    }

    @Transactional(readOnly = true)
    public CalendarEvent get(UUID userId, UUID id) {
        return calendarEvents.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Event"));
    }

    @Transactional(readOnly = true)
    public List<CalendarEvent> range(UUID userId, Instant from, Instant to) {
        checkRange(from, to);
        return calendarEvents.findOverlapping(userId, from, to);
    }

    @Transactional
    public CalendarEvent update(UUID userId, UUID id, EventFields f) {
        CalendarEvent e = get(userId, id);
        if (f.title() != null) e.setTitle(f.title().trim());
        if (f.description() != null) e.setDescription(blankToNull(f.description()));
        if (f.location() != null) e.setLocation(blankToNull(f.location()));
        if (f.allDay() != null) e.setAllDay(f.allDay());
        if (f.startsAt() != null || f.endsAt() != null) {
            Instant s = f.startsAt() != null ? f.startsAt() : e.getStartsAt();
            Instant en = f.endsAt() != null ? f.endsAt() : e.getEndsAt();
            validateTimes(s, en);
            e.reschedule(s, en);
        }
        e.touch(clock.instant());
        return calendarEvents.saveAndFlush(e);
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        calendarEvents.delete(get(userId, id));
        events.publish(userId, "calendar_event", id, "calendar.event_deleted");
    }

    /** Pairs of overlapping (non all-day) events in the range. */
    @Transactional(readOnly = true)
    public List<Conflict> conflicts(UUID userId, Instant from, Instant to) {
        List<CalendarEvent> list = range(userId, from, to).stream().filter(e -> !e.isAllDay()).toList();
        List<Conflict> result = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            for (int j = i + 1; j < list.size(); j++) {
                CalendarEvent a = list.get(i), b = list.get(j);
                if (!b.getStartsAt().isBefore(a.getEndsAt())) break; // sorted by start: no later event can overlap a
                if (a.overlaps(b)) {
                    Instant s = a.getStartsAt().isAfter(b.getStartsAt()) ? a.getStartsAt() : b.getStartsAt();
                    Instant en = a.getEndsAt().isBefore(b.getEndsAt()) ? a.getEndsAt() : b.getEndsAt();
                    result.add(new Conflict(a, b, s, en));
                }
            }
        }
        return result;
    }

    /** Free slots of at least {@code minMinutes} inside working hours (user's timezone) in the range. */
    @Transactional(readOnly = true)
    public List<Slot> availability(UUID userId, Instant from, Instant to, int minMinutes, LocalTime dayStart, LocalTime dayEnd) {
        if (!dayEnd.isAfter(dayStart)) throw ApiException.badRequest("Working day must end after it starts.");
        ZoneId zone = users.zoneOf(userId);
        List<CalendarEvent> busy = range(userId, from, to).stream().filter(e -> !e.isAllDay()).toList();
        List<Slot> free = new ArrayList<>();
        for (LocalDate d = from.atZone(zone).toLocalDate(); !d.atStartOfDay(zone).toInstant().isAfter(to); d = d.plusDays(1)) {
            Instant windowStart = max(d.atTime(dayStart).atZone(zone).toInstant(), from);
            Instant windowEnd = min(d.atTime(dayEnd).atZone(zone).toInstant(), to);
            Instant cursor = windowStart;
            for (CalendarEvent e : busy) {
                if (!e.getEndsAt().isAfter(cursor) || !e.getStartsAt().isBefore(windowEnd)) continue;
                if (e.getStartsAt().isAfter(cursor)) addSlot(free, cursor, e.getStartsAt(), minMinutes);
                cursor = max(cursor, e.getEndsAt());
            }
            addSlot(free, cursor, windowEnd, minMinutes);
        }
        return free;
    }

    private static void addSlot(List<Slot> slots, Instant s, Instant e, int minMinutes) {
        if (e.isAfter(s) && Duration.between(s, e).toMinutes() >= minMinutes) slots.add(new Slot(s, e));
    }

    private static void validateTimes(Instant s, Instant e) {
        if (s == null || e == null) throw ApiException.badRequest("Start and end times are required.");
        if (!e.isAfter(s)) throw ApiException.badRequest("An event must end after it starts.");
        if (Duration.between(s, e).compareTo(Duration.ofDays(31)) > 0) throw ApiException.badRequest("Events can be at most 31 days long.");
    }

    private static void checkRange(Instant from, Instant to) {
        if (from == null || to == null || !to.isAfter(from)) throw ApiException.badRequest("Provide a valid from/to range.");
        if (Duration.between(from, to).compareTo(MAX_RANGE) > 0) throw ApiException.badRequest("Range can be at most 92 days.");
    }

    private static Instant max(Instant a, Instant b) { return a.isAfter(b) ? a : b; }
    private static Instant min(Instant a, Instant b) { return a.isBefore(b) ? a : b; }
    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
