package app.nova.tasks.infrastructure;

import app.nova.tasks.domain.TaskDependency;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TaskDependencyRepository extends JpaRepository<TaskDependency, TaskDependency.Key> {

    List<TaskDependency> findByTaskId(UUID taskId);

    List<TaskDependency> findByTaskIdIn(List<UUID> taskIds);
}
