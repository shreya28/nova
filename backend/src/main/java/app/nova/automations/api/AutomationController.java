package app.nova.automations.api;

import app.nova.automations.application.AutomationRules;
import app.nova.automations.application.AutomationService;
import app.nova.shared.security.CurrentUser;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/automations")
public class AutomationController {

    private final AutomationService automations;

    public AutomationController(AutomationService automations) {
        this.automations = automations;
    }

    public record AutomationRequest(String name, String triggerType, String triggerEvent, LocalTime scheduleTime, List<Map<String, Object>> conditions,
                                    String actionType, Map<String, Object> actionParams, String approvalMode) {
        AutomationService.Definition toDefinition() {
            return new AutomationService.Definition(name, triggerType, triggerEvent, scheduleTime, conditions, actionType, actionParams, approvalMode);
        }
    }

    /** What the editor can offer: triggers and the facts each provides. */
    @GetMapping("/catalog")
    public Map<String, Object> catalog() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("events", AutomationRules.TRIGGER_FIELDS);
        out.put("schedule", AutomationRules.SCHEDULE_FIELDS);
        out.put("actions", List.of("CREATE_TASK", "NOTIFY", "BRIEFING"));
        return out;
    }

    @GetMapping
    public List<AutomationService.AutomationView> list() {
        return automations.list(CurrentUser.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AutomationService.AutomationView create(@RequestBody AutomationRequest r) {
        return automations.create(CurrentUser.id(), r.toDefinition(), "USER");
    }

    @GetMapping("/{id}")
    public AutomationService.AutomationView get(@PathVariable UUID id) {
        return automations.get(CurrentUser.id(), id);
    }

    @PatchMapping("/{id}")
    public AutomationService.AutomationView update(@PathVariable UUID id, @RequestBody AutomationRequest r) {
        return automations.update(CurrentUser.id(), id, r.toDefinition());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        automations.delete(CurrentUser.id(), id);
    }

    @PostMapping("/{id}/pause")
    public AutomationService.AutomationView pause(@PathVariable UUID id) {
        return automations.setPaused(CurrentUser.id(), id, true);
    }

    @PostMapping("/{id}/resume")
    public AutomationService.AutomationView resume(@PathVariable UUID id) {
        return automations.setPaused(CurrentUser.id(), id, false);
    }

    @PostMapping("/{id}/run")
    public AutomationService.ExecutionView runNow(@PathVariable UUID id) {
        return automations.runNow(CurrentUser.id(), id);
    }

    @GetMapping("/{id}/executions")
    public List<AutomationService.ExecutionView> executions(@PathVariable UUID id, @RequestParam(defaultValue = "20") int limit) {
        return automations.executions(CurrentUser.id(), id, null, limit);
    }

    /** Recent executions across all automations; {@code status=AWAITING_APPROVAL} lists what needs a decision. */
    @GetMapping("/executions")
    public List<AutomationService.ExecutionView> allExecutions(@RequestParam(required = false) String status, @RequestParam(defaultValue = "20") int limit) {
        return automations.executions(CurrentUser.id(), null, status, limit);
    }

    @PostMapping("/executions/{executionId}/approve")
    public AutomationService.ExecutionView approve(@PathVariable UUID executionId) {
        return automations.approve(CurrentUser.id(), executionId);
    }

    @PostMapping("/executions/{executionId}/reject")
    public AutomationService.ExecutionView reject(@PathVariable UUID executionId) {
        return automations.reject(CurrentUser.id(), executionId);
    }
}
