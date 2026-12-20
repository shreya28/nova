package app.nova.intelligence.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "conversation")
public class Conversation {

    @Id
    private UUID id;
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;
    @Column(nullable = false)
    private String title;
    @Enumerated(EnumType.STRING)
    @Column(name = "data_class", nullable = false)
    private DataClass dataClass;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Conversation() {}

    public Conversation(UUID id, UUID userId, String title, DataClass dataClass, Instant now) {
        this.id = id;
        this.userId = userId;
        this.title = title;
        this.dataClass = dataClass;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** Sticky: a conversation can become PERSONAL but never goes back to GENERAL. */
    public void escalate(DataClass to) {
        if (to == DataClass.PERSONAL) this.dataClass = DataClass.PERSONAL;
    }

    public void touch(Instant now) { this.updatedAt = now; }
    public void rename(String title, Instant now) { this.title = title; this.updatedAt = now; }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getTitle() { return title; }
    public DataClass getDataClass() { return dataClass; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
