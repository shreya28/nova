package app.nova.intelligence.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Something the user asked NOVA to remember. Always visible, editable and deletable by the user. */
@Entity
@Table(name = "memory_item")
public class MemoryItem {

    public static final Set<String> CATEGORIES = Set.of("GENERAL", "PREFERENCE", "PERSON", "GOAL", "ROUTINE");

    @Id
    private UUID id;
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;
    @Column(nullable = false)
    private String content;
    @Column(nullable = false)
    private String category;
    @Column(nullable = false, updatable = false)
    private String source;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MemoryItem() {}

    public MemoryItem(UUID id, UUID userId, String content, String category, String source, Instant now) {
        this.id = id;
        this.userId = userId;
        this.content = content;
        this.category = category;
        this.source = source;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(String content, String category, Instant now) {
        if (content != null) this.content = content;
        if (category != null) this.category = category;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getContent() { return content; }
    public String getCategory() { return category; }
    public String getSource() { return source; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
