package app.nova.calendar.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "calendar_event")
public class CalendarEvent {

    @Id
    private UUID id;
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;
    @Column(nullable = false)
    private String title;
    private String description;
    private String location;
    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;
    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;
    @Column(name = "all_day", nullable = false)
    private boolean allDay;
    @Column(nullable = false)
    private String source;
    @Column(name = "external_id")
    private String externalId;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Version
    private long version;

    protected CalendarEvent() {}

    public CalendarEvent(UUID id, UUID userId, String title, Instant startsAt, Instant endsAt, Instant now) {
        this.id = id;
        this.userId = userId;
        this.title = title;
        this.source = "NOVA";
        this.createdAt = now;
        this.updatedAt = now;
        reschedule(startsAt, endsAt);
    }

    public void reschedule(Instant startsAt, Instant endsAt) {
        if (!endsAt.isAfter(startsAt)) throw new IllegalArgumentException("An event must end after it starts.");
        this.startsAt = startsAt;
        this.endsAt = endsAt;
    }

    public boolean overlaps(CalendarEvent other) {
        return startsAt.isBefore(other.endsAt) && other.startsAt.isBefore(endsAt);
    }

    public void setTitle(String title) { this.title = title; }
    public void setDescription(String description) { this.description = description; }
    public void setLocation(String location) { this.location = location; }
    public void setAllDay(boolean allDay) { this.allDay = allDay; }
    public void touch(Instant now) { this.updatedAt = now; }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getLocation() { return location; }
    public Instant getStartsAt() { return startsAt; }
    public Instant getEndsAt() { return endsAt; }
    public boolean isAllDay() { return allDay; }
    public String getSource() { return source; }
    public long getVersion() { return version; }
}
