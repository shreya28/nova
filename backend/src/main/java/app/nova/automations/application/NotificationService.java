package app.nova.automations.application;

import app.nova.automations.infrastructure.NotificationStore;
import app.nova.identity.application.UserService;
import app.nova.shared.Ids;
import app.nova.shared.error.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The in-app inbox behind the Notification agent. NOVA never sends email, SMS or push messages: a notification is a
 * row the user sees in the app. During quiet hours it is held back until they end.
 */
@Service
public class NotificationService {

    public record NotificationView(UUID id, String kind, String title, String body, String link, Instant deliveredAt, boolean read) {}

    public record Inbox(List<NotificationView> items, long unread, long heldForQuietHours) {}

    public record Settings(LocalTime quietStart, LocalTime quietEnd, String timezone) {}

    private final NotificationStore store;
    private final UserService users;
    private final Clock clock;

    public NotificationService(NotificationStore store, UserService users, Clock clock) {
        this.store = store;
        this.users = users;
        this.clock = clock;
    }

    /**
     * Adds a notification, held until quiet hours end. A {@code sourceRef} (such as "automation-run:&lt;id&gt;") makes
     * it idempotent. Returns the time it will show.
     */
    @Transactional
    public Instant notify(UUID userId, String kind, String title, String body, String link, String sourceRef) {
        Instant now = clock.instant();
        Instant at = store.quietHours(userId).map(q -> deliverAfter(now, users.zoneOf(userId), q.start(), q.end())).orElse(now);
        store.insert(Ids.newId(clock), userId, kind, cap(title, 200), cap(body, 1000), link, sourceRef, at, now);
        return at;
    }

    /** A reminder for a set time: shown at {@code at}, or when quiet hours end if {@code at} falls inside them. */
    @Transactional
    public Instant notifyAt(UUID userId, String kind, String title, String body, String link, String sourceRef, Instant at) {
        Instant shown = store.quietHours(userId).map(q -> deliverAfter(at, users.zoneOf(userId), q.start(), q.end())).orElse(at);
        store.insert(Ids.newId(clock), userId, kind, cap(title, 200), cap(body, 1000), link, sourceRef, shown, clock.instant());
        return shown;
    }

    @Transactional(readOnly = true)
    public Inbox inbox(UUID userId) {
        Instant now = clock.instant();
        List<NotificationView> items = store.delivered(userId, now, 50).stream()
                .map(r -> new NotificationView(r.id(), r.kind(), r.title(), r.body(), r.link(), r.deliverAfter(), r.readAt() != null)).toList();
        return new Inbox(items, store.unread(userId, now), store.pending(userId, now));
    }

    @Transactional
    public void markRead(UUID userId, UUID id) {
        if (!store.markRead(userId, id, clock.instant())) throw ApiException.notFound("Notification");
    }

    @Transactional
    public int markAllRead(UUID userId) {
        return store.markAllRead(userId, clock.instant());
    }

    @Transactional(readOnly = true)
    public Settings settings(UUID userId) {
        var q = store.quietHours(userId);
        return new Settings(q.map(NotificationStore.QuietHours::start).orElse(null), q.map(NotificationStore.QuietHours::end).orElse(null),
                users.timezoneOf(userId));
    }

    @Transactional
    public Settings saveSettings(UUID userId, LocalTime quietStart, LocalTime quietEnd) {
        if ((quietStart == null) != (quietEnd == null)) throw ApiException.badRequest("Set both the start and the end of quiet hours, or neither.");
        if (quietStart != null && quietStart.equals(quietEnd)) throw ApiException.badRequest("Quiet hours must start and end at different times.");
        store.saveQuietHours(userId, quietStart, quietEnd, clock.instant());
        return settings(userId);
    }

    /**
     * When a notification created at {@code now} may show. Quiet hours are local times and may cross midnight
     * (22:00–07:00). Outside them: now. Inside: the next end of quiet hours.
     */
    static Instant deliverAfter(Instant now, ZoneId zone, LocalTime start, LocalTime end) {
        ZonedDateTime local = now.atZone(zone);
        LocalTime t = local.toLocalTime();
        LocalDate d = local.toLocalDate();
        boolean overnight = start.isAfter(end);
        boolean quiet = overnight ? !t.isBefore(start) || t.isBefore(end) : !t.isBefore(start) && t.isBefore(end);
        if (!quiet) return now;
        LocalDate endDay = overnight && !t.isBefore(start) ? d.plusDays(1) : d;
        return endDay.atTime(end).atZone(zone).toInstant();
    }

    private static String cap(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
