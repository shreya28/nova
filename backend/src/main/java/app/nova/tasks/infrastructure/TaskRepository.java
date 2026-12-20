package app.nova.tasks.infrastructure;

import app.nova.tasks.domain.Task;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface TaskRepository extends JpaRepository<Task, UUID>, JpaSpecificationExecutor<Task> {

    Optional<Task> findByIdAndUserId(UUID id, UUID userId);

    List<Task> findByUserIdAndParentTaskIdOrderByCreatedAt(UUID userId, UUID parentTaskId);

    List<Task> findByUserIdAndIdIn(UUID userId, Collection<UUID> ids);

    @Query("select count(t) from Task t where t.userId = :userId and t.status <> app.nova.tasks.domain.Task.Status.DONE and t.dueAt < :before")
    long countOpenDueBefore(UUID userId, Instant before);

    @Query("select t from Task t where t.userId = :userId and t.completedAt >= :from order by t.completedAt")
    List<Task> findCompletedSince(UUID userId, Instant from);
}
