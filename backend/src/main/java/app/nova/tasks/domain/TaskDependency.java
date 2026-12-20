package app.nova.tasks.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.UUID;

/** "task depends on dependsOn": task cannot be completed until dependsOn is done. */
@Entity
@Table(name = "task_dependency")
@IdClass(TaskDependency.Key.class)
public class TaskDependency {

    @Id
    @Column(name = "task_id")
    private UUID taskId;

    @Id
    @Column(name = "depends_on_task_id")
    private UUID dependsOnTaskId;

    protected TaskDependency() {}

    public TaskDependency(UUID taskId, UUID dependsOnTaskId) {
        this.taskId = taskId;
        this.dependsOnTaskId = dependsOnTaskId;
    }

    public UUID getTaskId() { return taskId; }
    public UUID getDependsOnTaskId() { return dependsOnTaskId; }

    public record Key(UUID taskId, UUID dependsOnTaskId) implements Serializable {
        public Key() { this(null, null); }
    }
}
