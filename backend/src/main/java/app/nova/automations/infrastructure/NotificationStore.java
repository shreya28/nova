package app.nova.automations.infrastructure;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** In-app notifications, quiet hours and daily briefings. Nothing here is ever sent outside NOVA. */
@Repository
public class NotificationStore {

    public record NotificationRow(UUID id, String kind, String title, String body, String link, String sourceRef, Instant deliverAfter,
                                  Instant createdAt, Instant readAt) {}

    public record QuietHours(LocalTime start, LocalTime end) {}

    private final JdbcTemplate jdbc;

    public NotificationStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Inserts a notification; with a source ref, the same source never notifies twice. Returns false if it already exists. */
    /** Briefings are a daily convenience; keeping them longer would only keep personal details longer. */
    public int purgeBriefingsBefore(java.time.LocalDate day) {
        return jdbc.update("delete from briefing where for_date < ?", day);
    }

    public boolean insert(UUID id, UUID userId, String kind, String title, String body, String link, String sourceRef, Instant deliverAfter, Instant now) {
        return jdbc.update("""
                insert into notification (id, user_id, kind, title, body, link, source_ref, deliver_after, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?) on conflict do nothing""",
                id, userId, kind, title, body, link, sourceRef, Timestamp.from(deliverAfter), Timestamp.from(now)) == 1;
    }

    /** Notifications that are due (quiet hours over), newest first. */
    public List<NotificationRow> delivered(UUID userId, Instant now, int limit) {
        return jdbc.query("""
                select id, kind, title, body, link, source_ref, deliver_after, created_at, read_at from notification
                where user_id = ? and deliver_after <= ? order by deliver_after desc, id desc limit ?""",
                (rs, i) -> new NotificationRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getString(6), rs.getTimestamp(7).toInstant(), rs.getTimestamp(8).toInstant(),
                        rs.getTimestamp(9) == null ? null : rs.getTimestamp(9).toInstant()), userId, Timestamp.from(now), limit);
    }

    public long unread(UUID userId, Instant now) {
        Long n = jdbc.queryForObject("select count(*) from notification where user_id = ? and deliver_after <= ? and read_at is null",
                Long.class, userId, Timestamp.from(now));
        return n == null ? 0 : n;
    }

    public long pending(UUID userId, Instant now) {
        Long n = jdbc.queryForObject("select count(*) from notification where user_id = ? and deliver_after > ?", Long.class, userId, Timestamp.from(now));
        return n == null ? 0 : n;
    }

    public boolean markRead(UUID userId, UUID id, Instant now) {
        return jdbc.update("update notification set read_at = coalesce(read_at, ?) where id = ? and user_id = ? and deliver_after <= ?",
                Timestamp.from(now), id, userId, Timestamp.from(now)) == 1;
    }

    public int markAllRead(UUID userId, Instant now) {
        return jdbc.update("update notification set read_at = ? where user_id = ? and read_at is null and deliver_after <= ?",
                Timestamp.from(now), userId, Timestamp.from(now));
    }

    public Optional<QuietHours> quietHours(UUID userId) {
        return jdbc.query("select quiet_start, quiet_end from notification_settings where user_id = ? and quiet_start is not null",
                (rs, i) -> new QuietHours(rs.getObject(1, LocalTime.class), rs.getObject(2, LocalTime.class)), userId).stream().findFirst();
    }

    public void saveQuietHours(UUID userId, LocalTime start, LocalTime end, Instant now) {
        jdbc.update("""
                insert into notification_settings (user_id, quiet_start, quiet_end, updated_at) values (?, ?, ?, ?)
                on conflict (user_id) do update set quiet_start = excluded.quiet_start, quiet_end = excluded.quiet_end, updated_at = excluded.updated_at""",
                userId, start, end, Timestamp.from(now));
    }

    public Optional<String> briefing(UUID userId, LocalDate date) {
        return jdbc.queryForList("select content::text from briefing where user_id = ? and for_date = ?", String.class, userId, date).stream().findFirst();
    }

    public void saveBriefing(UUID userId, LocalDate date, String json, Instant now) {
        jdbc.update("""
                insert into briefing (user_id, for_date, content, created_at) values (?, ?, cast(? as jsonb), ?)
                on conflict (user_id, for_date) do update set content = excluded.content, created_at = excluded.created_at""",
                userId, date, json, Timestamp.from(now));
    }
}
