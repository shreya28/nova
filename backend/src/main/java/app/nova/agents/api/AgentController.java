package app.nova.agents.api;

import app.nova.agents.application.AgentService;
import app.nova.agents.application.AgentViews.RunView;
import app.nova.agents.application.AgentViews.StepView;
import app.nova.shared.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1/agents")
public class AgentController {

    private static final Logger log = LoggerFactory.getLogger(AgentController.class);
    private static final ExecutorService WORKERS = Executors.newVirtualThreadPerTaskExecutor();

    private final AgentService agents;

    public AgentController(AgentService agents) {
        this.agents = agents;
    }

    public record RunRequest(@NotBlank @Size(max = AgentService.MAX_GOAL_CHARS) String goal) {}

    public record ToolView(String name, String permission, String description) {}

    public record AgentView(String key, String name, String description, boolean live, Integer plannedPhase, boolean enabled,
                            boolean canSwitchOff, List<ToolView> tools) {
        static AgentView of(AgentService.AgentSetting s) {
            var i = s.info();
            return new AgentView(i.key(), i.name(), i.description(), i.live(), i.plannedPhase(), s.enabled(), i.canSwitchOff(),
                    s.tools().stream().map(t -> new ToolView(t.name(), t.permission().name(), t.description())).toList());
        }
    }

    public record SettingRequest(@NotNull Boolean enabled) {}

    @GetMapping
    public List<AgentView> list() {
        return agents.settings(CurrentUser.id()).stream().map(AgentView::of).toList();
    }

    @PatchMapping("/{key}")
    public AgentView update(@PathVariable String key, @Valid @RequestBody SettingRequest req) {
        return AgentView.of(agents.setEnabled(CurrentUser.id(), key, req.enabled()));
    }

    /**
     * Runs a request and streams progress as server-sent events: run, plan, step (repeated), text (repeated), then
     * done or error. The run carries on and is saved even if the client disconnects.
     */
    @PostMapping(value = "/runs", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter run(@Valid @RequestBody RunRequest req) {
        UUID userId = CurrentUser.id();
        String goal = agents.validate(userId, req.goal());
        SseEmitter emitter = new SseEmitter(600_000L);
        Stream out = new Stream(emitter);
        WORKERS.submit(() -> {
            try {
                RunView view = agents.run(userId, goal, new AgentService.Listener() {
                    @Override public void onRun(UUID runId) { out.send("run", Map.of("runId", runId)); }
                    @Override public void onPlan(List<StepView> planned) { out.send("plan", Map.of("steps", planned)); }
                    @Override public void onStep(StepView step) { out.send("step", step); }
                    @Override public void onText(String text) { out.send("text", Map.of("t", text)); }
                });
                if ("FAILED".equals(view.status())) out.send("error", Map.of("message", view.error(), "run", view));
                else out.send("done", view);
            } catch (RuntimeException e) {
                log.error("Agent run failed: {}", e.getClass().getSimpleName(), e);
                out.send("error", Map.of("message", "Something went wrong while the agents were working. Please try again."));
            } finally {
                out.complete();
            }
        });
        return emitter;
    }

    @GetMapping("/runs")
    public List<RunView> runs(@RequestParam(defaultValue = "20") int limit) {
        return agents.recent(CurrentUser.id(), limit);
    }

    @GetMapping("/runs/{id}")
    public RunView run(@PathVariable UUID id) {
        return agents.get(CurrentUser.id(), id);
    }

    /** Sends events until the client goes away, then stays quiet so the run can finish. */
    private static final class Stream {
        private final SseEmitter emitter;
        private volatile boolean gone;

        Stream(SseEmitter emitter) {
            this.emitter = emitter;
            emitter.onError(e -> gone = true);
            emitter.onTimeout(() -> gone = true);
        }

        void send(String name, Object data) {
            if (gone) return;
            try {
                emitter.send(SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException e) {
                gone = true;
            }
        }

        void complete() {
            try {
                emitter.complete();
            } catch (IllegalStateException e) {
                // already completed
            }
        }
    }
}
