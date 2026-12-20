package app.nova.tasks.api;

import app.nova.identity.application.UserService;
import app.nova.shared.security.CurrentUser;
import app.nova.shared.web.PageResponse;
import app.nova.shared.web.Versions;
import app.nova.tasks.application.TaskService;
import app.nova.tasks.application.TaskService.TaskFields;
import app.nova.tasks.application.TaskTextParser;
import app.nova.tasks.domain.Task;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tasks")
@Tag(name = "Tasks")
public class TaskController {

    private final TaskService service;
    private final TaskTextParser parser;
    private final UserService users;
    private final Clock clock;

    public TaskController(TaskService service, TaskTextParser parser, UserService users, Clock clock) {
        this.service = service;
        this.parser = parser;
        this.users = users;
        this.clock = clock;
    }

    public record CreateTaskRequest(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 5000) String notes,
            @Min(1) @Max(4) Integer priority,
            Instant dueAt,
            @Min(1) @Max(10080) Integer estimatedMinutes,
            @Size(max = 40) String recurrenceRule,
            UUID parentTaskId) {}

    /** Partial update: null = unchanged; use the clear* flags to remove a value. */
    public record UpdateTaskRequest(
            @Size(min = 1, max = 200) String title,
            @Size(max = 5000) String notes,
            @Min(1) @Max(4) Integer priority,
            Instant dueAt, Boolean clearDueAt,
            @Min(1) @Max(10080) Integer estimatedMinutes, Boolean clearEstimate,
            @Size(max = 40) String recurrenceRule, Boolean clearRecurrence,
            Task.Status status) {}

    public record ParseRequest(@NotBlank @Size(max = 300) String text) {}

    public record DependencyRequest(@NotNull UUID dependsOnTaskId) {}

    public record TaskResponse(UUID id, UUID parentTaskId, String title, String notes, Task.Status status, int priority,
                               Instant dueAt, Integer estimatedMinutes, String recurrenceRule, Instant completedAt,
                               Instant createdAt, Instant updatedAt, long version, List<UUID> dependsOn) {
        static TaskResponse from(Task t, List<UUID> deps) {
            return new TaskResponse(t.getId(), t.getParentTaskId(), t.getTitle(), t.getNotes(), t.getStatus(), t.getPriority(),
                    t.getDueAt(), t.getEstimatedMinutes(), t.getRecurrenceRule(), t.getCompletedAt(), t.getCreatedAt(), t.getUpdatedAt(),
                    t.getVersion(), deps == null ? List.of() : deps);
        }
    }

    @GetMapping
    public PageResponse<TaskResponse> list(@RequestParam(required = false) Task.Status status,
                                           @RequestParam(required = false) Instant dueBefore,
                                           @RequestParam(required = false) Instant dueAfter,
                                           @RequestParam(required = false) UUID parentTaskId,
                                           @RequestParam(defaultValue = "true") boolean topLevelOnly,
                                           @RequestParam(required = false) String q,
                                           @RequestParam(defaultValue = "0") @Min(0) int page,
                                           @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size,
                                           @RequestParam(defaultValue = "smart") String sort) {
        Sort order = switch (sort) {
            case "due" -> Sort.by(Sort.Order.asc("dueAt").nullsLast(), Sort.Order.asc("priority"));
            case "created" -> Sort.by(Sort.Order.desc("createdAt"));
            default -> Sort.by(Sort.Order.asc("priority"), Sort.Order.asc("dueAt").nullsLast(), Sort.Order.desc("createdAt"));
        };
        UUID user = CurrentUser.id();
        Page<Task> result = service.list(user, status, dueBefore, dueAfter, parentTaskId, topLevelOnly, q, PageRequest.of(page, Math.min(size, 200), order));
        Map<UUID, List<UUID>> deps = service.dependenciesOf(result.getContent().stream().map(Task::getId).toList());
        return PageResponse.of(result, t -> TaskResponse.from(t, deps.get(t.getId())));
    }

    @PostMapping
    public ResponseEntity<TaskResponse> create(@Valid @RequestBody CreateTaskRequest r) {
        Task t = service.create(CurrentUser.id(), new TaskFields(r.title(), r.notes(), r.priority(), r.dueAt(), false, r.estimatedMinutes(), false,
                r.recurrenceRule(), false, null, r.parentTaskId()));
        return ResponseEntity.status(HttpStatus.CREATED).eTag(Versions.etag(t.getVersion())).body(TaskResponse.from(t, List.of()));
    }

    /** Turns free text into a draft task (not saved) so the user can confirm it. */
    @PostMapping("/parse")
    public Map<String, Object> parse(@Valid @RequestBody ParseRequest r) {
        UUID user = CurrentUser.id();
        var p = parser.parse(r.text(), ZonedDateTime.now(clock.withZone(users.zoneOf(user))));
        var draft = new java.util.LinkedHashMap<String, Object>();
        draft.put("title", p.title());
        draft.put("dueAt", p.dueAt() == null ? null : p.dueAt().toInstant());
        draft.put("priority", p.priority());
        draft.put("recurrenceRule", p.recurrenceRule());
        draft.put("estimatedMinutes", p.estimatedMinutes());
        return draft;
    }

    @GetMapping("/{id}")
    public ResponseEntity<TaskResponse> get(@PathVariable UUID id) {
        var v = service.view(CurrentUser.id(), id);
        return Versions.withEtag(TaskResponse.from(v.task(), v.dependsOn()), v.task().getVersion());
    }

    @PatchMapping("/{id}")
    public ResponseEntity<TaskResponse> update(@PathVariable UUID id, @Valid @RequestBody UpdateTaskRequest r,
                                               @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        UUID user = CurrentUser.id();
        long expected = -1;
        if (ifMatch != null && !ifMatch.isBlank() && !ifMatch.equals("*")) {
            Versions.checkIfMatch(ifMatch, service.get(user, id).getVersion());
            expected = Long.parseLong(ifMatch.replace("\"", "").trim());
        }
        Task t = service.update(user, id, new TaskFields(r.title(), r.notes(), r.priority(), r.dueAt(), Boolean.TRUE.equals(r.clearDueAt()),
                r.estimatedMinutes(), Boolean.TRUE.equals(r.clearEstimate()), r.recurrenceRule(), Boolean.TRUE.equals(r.clearRecurrence()),
                r.status(), null), expected);
        var v = service.view(user, t.getId());
        return Versions.withEtag(TaskResponse.from(v.task(), v.dependsOn()), v.task().getVersion());
    }

    @PostMapping("/{id}/complete")
    public TaskResponse complete(@PathVariable UUID id) {
        UUID user = CurrentUser.id();
        service.complete(user, id);
        var v = service.view(user, id);
        return TaskResponse.from(v.task(), v.dependsOn());
    }

    @PostMapping("/{id}/reopen")
    public TaskResponse reopen(@PathVariable UUID id) {
        UUID user = CurrentUser.id();
        service.reopen(user, id);
        var v = service.view(user, id);
        return TaskResponse.from(v.task(), v.dependsOn());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(CurrentUser.id(), id);
    }

    @GetMapping("/{id}/subtasks")
    public List<TaskResponse> subtasks(@PathVariable UUID id) {
        return service.subtasks(CurrentUser.id(), id).stream().map(t -> TaskResponse.from(t, List.of())).toList();
    }

    @PostMapping("/{id}/dependencies")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addDependency(@PathVariable UUID id, @Valid @RequestBody DependencyRequest r) {
        service.addDependency(CurrentUser.id(), id, r.dependsOnTaskId());
    }

    @DeleteMapping("/{id}/dependencies/{dependsOnId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeDependency(@PathVariable UUID id, @PathVariable UUID dependsOnId) {
        service.removeDependency(CurrentUser.id(), id, dependsOnId);
    }
}
