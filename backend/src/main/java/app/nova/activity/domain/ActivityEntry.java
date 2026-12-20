package app.nova.activity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One line in the user's activity history. The id is the originating event's id. */
@Entity
@Table(name = "activity_entry")
public class ActivityEntry {

    @Id
    private UUID id;
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;
    @Column(name = "event_type", nullable = false, updatable = false)
    private String eventType;
    @Column(name = "aggregate_type", nullable = false, updatable = false)
    private String aggregateType;
    @Column(name = "aggregate_id", updatable = false)
    private UUID aggregateId;
    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;
    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    protected ActivityEntry() {}

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getEventType() { return eventType; }
    public String getAggregateType() { return aggregateType; }
    public UUID getAggregateId() { return aggregateId; }
    public Instant getOccurredAt() { return occurredAt; }
    public Instant getRecordedAt() { return recordedAt; }
}
