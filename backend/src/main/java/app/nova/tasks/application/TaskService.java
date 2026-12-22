package app.nova.tasks.application;

import app.nova.identity.application.UserService;
import app.nova.shared.Ids;
import app.nova.shared.error.ApiException;
import app.nova.tasks.domain.Recurrence;
import app.nova.tasks.domain.Task;
import app.nova.tasks.domain.TaskDependency;
import app.nova.tasks.infrastructure.TaskDependencyRepository;
import app.nova.tasks.infrastructure.TaskRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import app.nova.shared.events.EventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** All operations are scoped to the calling user; another user's task is indistinguishable from a missing one. */
@Service
public class TaskService {

    private final TaskRepository tasks;
    private final TaskDependencyRepository dependencies;
    private final UserService users;
    private final Clock clock;
    private final EventPublisher events;

    public TaskService(TaskRepository tasks, TaskDependencyRepository dependencies, UserService users, Clock clock, EventPublisher events) {
        this.events = events;
        this.tasks = tasks;
        this.dependencies = dependencies;
        this.users = users;
        this.clock = clock;
    }

    public record TaskFields(String title, String notes, Integer priority, Instant dueAt, boolean clearDueAt,
                             Integer estimatedMinutes, boolean clearEstimate, String recurrenceRule, boolean clearRecurrence,
                             Task.Status status, UUID parentTaskId) {}

    public record TaskView(Task task, List<UUID> dependsOn, int subtaskCount) {}

    @Transactional
    public Task create(UUID userId, TaskFields f) {
        Instant now = clock.instant();
        Task t = new Task(Ids.newId(clock), userId, f.title().trim(), now);
        if (f.parentTaskId() != null) {
            Task parent = get(userId, f.parentTaskId());
            if (parent.getParentTaskId() != null) throw ApiException.badRequest("Subtasks can only be one level deep.");
            t.setParentTaskId(parent.getId());
        }
        apply(t, f, now);
        Task saved = tasks.save(t);
        events.publish(userId, "task", saved.getId(), "task.created",
                java.util.Map.of("priority", saved.getPriority(), "hasDueDate", saved.getDueAt() != null, "recurring", saved.getRecurrenceRule() != null,
                        "subtask", saved.getParentTaskId() != null));
        return saved;
    }

    @Transactional(readOnly = true)
    public Task get(UUID userId, UUID id) {
        return tasks.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Task"));
    }

    @Transactional(readOnly = true)
    public TaskView view(UUID userId, UUID id) {
        Task t = get(userId, id);
        List<UUID> deps = dependencies.findByTaskId(id).stream().map(TaskDependency::getDependsOnTaskId).toList();
        int subtasks = tasks.findByUserIdAndParentTaskIdOrderByCreatedAt(userId, id).size();
        return new TaskView(t, deps, subtasks);
    }

    /** Open (not done) tasks due before an instant: for overdue counts. */
    @Transactional(readOnly = true)
    public long countOpenDueBefore(UUID userId, Instant before) {
        return tasks.countOpenDueBefore(userId, before);
    }

    /** Tasks completed since an instant, oldest first. */
    @Transactional(readOnly = true)
    public List<Task> completedSince(UUID userId, Instant from) {
        return tasks.findCompletedSince(userId, from);
    }

    @Transactional(readOnly = true)
    public Page<Task> list(UUID userId, Task.Status status, Instant dueBefore, Instant dueAfter, UUID parentTaskId, boolean topLevelOnly, String query, Pageable pageable) {
        Specification<Task> spec = (root, q, cb) -> cb.equal(root.get("userId"), userId);
        if (status != null) spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), status));
        if (dueBefore != null) spec = spec.and((root, q, cb) -> cb.lessThan(root.get("dueAt"), dueBefore));
        if (dueAfter != null) spec = spec.and((root, q, cb) -> cb.greaterThanOrEqualTo(root.get("dueAt"), dueAfter));
        if (parentTaskId != null) spec = spec.and((root, q, cb) -> cb.equal(root.get("parentTaskId"), parentTaskId));
        else if (topLevelOnly) spec = spec.and((root, q, cb) -> cb.isNull(root.get("parentTaskId")));
        if (query != null && !query.isBlank()) {
            String like = "%" + query.trim().toLowerCase().replace("%", "\\%").replace("_", "\\_") + "%";
            spec = spec.and((root, q, cb) -> cb.like(cb.lower(root.get("title")), like, '\\'));
        }
        return tasks.findAll(spec, pageable);
    }

    @Transactional(readOnly = true)
    public Map<UUID, List<UUID>> dependenciesOf(List<UUID> taskIds) {
        if (taskIds.isEmpty()) return Map.of();
        return dependencies.findByTaskIdIn(taskIds).stream()
                .collect(Collectors.groupingBy(TaskDependency::getTaskId, Collectors.mapping(TaskDependency::getDependsOnTaskId, Collectors.toList())));
    }

    @Transactional
    public Task update(UUID userId, UUID id, TaskFields f, long expectedVersion) {
        Task t = get(userId, id);
        if (t.getVersion() != expectedVersion && expectedVersion >= 0) {
            throw new ApiException(org.springframework.http.HttpStatus.PRECONDITION_FAILED, "stale-version", "This item was changed elsewhere. Reload and try again.");
        }
        Instant now = clock.instant();
        if (f.status() == Task.Status.DONE && t.getStatus() != Task.Status.DONE) {
            return complete(userId, id);
        }
        apply(t, f, now);
        t.touch(now);
        return t;
    }

    /** Completes a task. Blocked while dependencies are open. A recurring task spawns its next occurrence. */
    @Transactional
    public Task complete(UUID userId, UUID id) {
        Task t = get(userId, id);
        if (t.getStatus() == Task.Status.DONE) return t;
        List<UUID> deps = dependencies.findByTaskId(id).stream().map(TaskDependency::getDependsOnTaskId).toList();
        long open = tasks.findByUserIdAndIdIn(userId, deps).stream().filter(d -> d.getStatus() != Task.Status.DONE).count();
        if (open > 0) throw ApiException.conflict("Finish the " + open + " task(s) this one depends on first.");
        Instant now = clock.instant();
        t.setStatus(Task.Status.DONE, now);
        if (t.getRecurrenceRule() != null && t.getDueAt() != null) {
            Task next = new Task(Ids.newId(clock), userId, t.getTitle(), now);
            next.setNotes(t.getNotes());
            next.setPriority(t.getPriority());
            next.setEstimatedMinutes(t.getEstimatedMinutes());
            next.setRecurrenceRule(t.getRecurrenceRule());
            next.setDueAt(Recurrence.next(t.getRecurrenceRule(), t.getDueAt(), users.zoneOf(userId)));
            tasks.save(next);
        }
        events.publish(userId, "task", t.getId(), "task.completed", java.util.Map.of("recurring", t.getRecurrenceRule() != null));
        return t;
    }

    @Transactional
    public Task reopen(UUID userId, UUID id) {
        Task t = get(userId, id);
        if (t.getStatus() == Task.Status.DONE) events.publish(userId, "task", t.getId(), "task.reopened");
        t.setStatus(Task.Status.TODO, clock.instant());
        return t;
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        tasks.delete(get(userId, id));
        events.publish(userId, "task", id, "task.deleted");
    }

    @Transactional
    public void addDependency(UUID userId, UUID taskId, UUID dependsOnId) {
        get(userId, taskId);
        get(userId, dependsOnId);
        if (taskId.equals(dependsOnId)) throw ApiException.badRequest("A task cannot depend on itself.");
        if (reachable(dependsOnId, taskId)) throw ApiException.conflict("That would create a circular dependency.");
        dependencies.save(new TaskDependency(taskId, dependsOnId));
    }

    @Transactional
    public void removeDependency(UUID userId, UUID taskId, UUID dependsOnId) {
        get(userId, taskId);
        dependencies.deleteById(new TaskDependency.Key(taskId, dependsOnId));
    }

    @Transactional(readOnly = true)
    public List<Task> subtasks(UUID userId, UUID id) {
        get(userId, id);
        return tasks.findByUserIdAndParentTaskIdOrderByCreatedAt(userId, id);
    }

    /** True if {@code to} is reachable from {@code from} following "depends on" edges. */
    private boolean reachable(UUID from, UUID to) {
        Set<UUID> seen = new HashSet<>();
        Deque<UUID> queue = new ArrayDeque<>(List.of(from));
        while (!queue.isEmpty()) {
            UUID cur = queue.poll();
            if (cur.equals(to)) return true;
            if (!seen.add(cur)) continue;
            dependencies.findByTaskId(cur).forEach(d -> queue.add(d.getDependsOnTaskId()));
        }
        return false;
    }

    private void apply(Task t, TaskFields f, Instant now) {
        if (f.title() != null) t.setTitle(f.title().trim());
        if (f.notes() != null) t.setNotes(f.notes().isBlank() ? null : f.notes());
        if (f.priority() != null) t.setPriority(f.priority());
        if (f.clearDueAt()) t.setDueAt(null);
        else if (f.dueAt() != null) t.setDueAt(f.dueAt());
        if (f.clearEstimate()) t.setEstimatedMinutes(null);
        else if (f.estimatedMinutes() != null) t.setEstimatedMinutes(f.estimatedMinutes());
        if (f.clearRecurrence()) t.setRecurrenceRule(null);
        else if (f.recurrenceRule() != null) {
            if (!Recurrence.isValid(f.recurrenceRule())) throw ApiException.badRequest("Recurrence must be FREQ=DAILY|WEEKLY|MONTHLY with optional ;INTERVAL=n.");
            t.setRecurrenceRule(f.recurrenceRule());
        }
        if (f.status() != null && f.status() != Task.Status.DONE) t.setStatus(f.status(), now);
    }
}
