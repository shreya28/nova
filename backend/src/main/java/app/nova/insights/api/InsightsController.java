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

    public InsightsController(InsightsService insights, WellnessService wellness) {
        this.insights = insights;
        this.wellness = wellness;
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
