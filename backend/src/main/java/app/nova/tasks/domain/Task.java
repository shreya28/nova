package app.nova.tasks.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "task")
public class Task {

    public enum Status { TODO, IN_PROGRESS, DONE }

    @Id
    private UUID id;
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;
    @Column(name = "parent_task_id")
    private UUID parentTaskId;
    @Column(nullable = false)
    private String title;
    private String notes;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @Column(nullable = false)
    private short priority;
    @Column(name = "due_at")
    private Instant dueAt;
    @Column(name = "estimated_minutes")
    private Integer estimatedMinutes;
    @Column(name = "recurrence_rule")
    private String recurrenceRule;
    @Column(name = "completed_at")
    private Instant completedAt;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Version
    private long version;

    protected Task() {}

    public Task(UUID id, UUID userId, String title, Instant now) {
        this.id = id;
        this.userId = userId;
        this.title = title;
        this.status = Status.TODO;
        this.priority = 3;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void setStatus(Status status, Instant now) {
        this.status = status;
        this.completedAt = status == Status.DONE ? (completedAt != null ? completedAt : now) : null;
        touch(now);
    }

    public void touch(Instant now) { this.updatedAt = now; }

    public void setTitle(String title) { this.title = title; }
    public void setNotes(String notes) { this.notes = notes; }
    public void setPriority(int priority) {
        if (priority < 1 || priority > 4) throw new IllegalArgumentException("priority must be 1-4");
        this.priority = (short) priority;
    }
    public void setDueAt(Instant dueAt) { this.dueAt = dueAt; }
    public void setEstimatedMinutes(Integer estimatedMinutes) { this.estimatedMinutes = estimatedMinutes; }
    public void setRecurrenceRule(String recurrenceRule) { this.recurrenceRule = recurrenceRule; }
    public void setParentTaskId(UUID parentTaskId) { this.parentTaskId = parentTaskId; }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public UUID getParentTaskId() { return parentTaskId; }
    public String getTitle() { return title; }
    public String getNotes() { return notes; }
    public Status getStatus() { return status; }
    public int getPriority() { return priority; }
    public Instant getDueAt() { return dueAt; }
    public Integer getEstimatedMinutes() { return estimatedMinutes; }
    public String getRecurrenceRule() { return recurrenceRule; }
    public Instant getCompletedAt() { return completedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getVersion() { return version; }
}
