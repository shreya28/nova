package app.nova.insights.api;

import app.nova.insights.application.InsightViews;
import app.nova.insights.application.InsightsService;
import app.nova.insights.application.WellnessService;
import app.nova.shared.error.ApiException;
import app.nova.shared.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/insights")
public class InsightsController {

    private final InsightsService insights;
    private final WellnessService wellness;
    private final app.nova.insights.application.SchedulingService scheduling;

    public InsightsController(InsightsService insights, WellnessService wellness, app.nova.insights.application.SchedulingService scheduling) {
        this.insights = insights;
        this.wellness = wellness;
        this.scheduling = scheduling;
    }

    public record AcceptRequest(@jakarta.validation.constraints.NotNull UUID taskId, @jakarta.validation.constraints.NotNull Instant start,
                                @jakarta.validation.constraints.NotNull Instant end) {}

    @GetMapping("/what-if")
    public InsightViews.WhatIf whatIf(@RequestParam String category, @RequestParam int changePercent) {
        if (category.isBlank() || category.length() > 60) throw ApiException.badRequest("Choose a category.");
        if (changePercent < -100 || changePercent > 200 || changePercent == 0) throw ApiException.badRequest("Choose a change between -100% and +200%.");
        try {
            return insights.whatIf(CurrentUser.id(), category.strip(), changePercent);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
        }
    }

    @GetMapping("/schedule-suggestions")
    public app.nova.insights.application.SchedulingService.Suggestions scheduleSuggestions() {
        return scheduling.suggest(CurrentUser.id());
    }

    /** Books one suggestion as a calendar block. Returns the new event's id. */
    @PostMapping("/schedule-suggestions/accept")
    @ResponseStatus(HttpStatus.CREATED)
    public java.util.Map<String, Object> accept(@Valid @RequestBody AcceptRequest r) {
        var e = scheduling.accept(CurrentUser.id(), r.taskId(), r.start(), r.end());
        return java.util.Map.of("eventId", e.getId(), "title", e.getTitle(), "start", e.getStartsAt(), "end", e.getEndsAt());
    }

    public record SuggestionRequest(@NotBlank @Size(max = 200) String title, Instant dueAt) {}

    @GetMapping("/overview")
    public InsightViews.Overview overview() {
        UUID user = CurrentUser.id();
        return new InsightViews.Overview(insights.mlEnabled(), insights.forecast(user), insights.anomalies(user),
                wellness.workload(user, null, null), insights.models(user));
    }

    @GetMapping("/forecast")
    public InsightViews.ForecastView forecast() {
        return insights.forecast(CurrentUser.id());
    }

    @GetMapping("/anomalies")
    public InsightViews.AnomalyReport anomalies() {
        return insights.anomalies(CurrentUser.id());
    }

    @PostMapping("/anomalies/{transactionId}/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dismiss(@PathVariable UUID transactionId) {
        insights.dismiss(CurrentUser.id(), transactionId);
    }

    @PostMapping("/task-suggestion")
    public InsightViews.TaskSuggestion suggest(@Valid @RequestBody SuggestionRequest req) {
        return insights.suggestTask(CurrentUser.id(), req.title(), req.dueAt());
    }

    @GetMapping("/models")
    public List<InsightViews.ModelStatus> models() {
        return insights.models(CurrentUser.id());
    }

    @GetMapping("/workload")
    public InsightViews.Workload workload(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        for (LocalDate d : new LocalDate[] {from, to}) {
            if (d != null && (d.getYear() < 2000 || d.getYear() > 2100)) throw ApiException.badRequest("Dates must be between the years 2000 and 2100.");
        }
        try {
            return wellness.workload(CurrentUser.id(), from, to);
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest(e.getMessage());
        }
    }

    @GetMapping("/patterns")
    public InsightViews.Patterns patterns() {
        return wellness.patterns(CurrentUser.id());
    }
}
