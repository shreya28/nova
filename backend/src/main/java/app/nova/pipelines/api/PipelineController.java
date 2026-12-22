package app.nova.pipelines.api;

import app.nova.pipelines.application.PipelineService;
import app.nova.pipelines.application.PipelineViews;
import app.nova.shared.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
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
@RequestMapping("/api/v1/pipelines")
public class PipelineController {

    private final PipelineService pipeline;

    public PipelineController(PipelineService pipeline) {
        this.pipeline = pipeline;
    }

    public record CorrectionRequest(@NotBlank @Size(max = 100) String provider, @NotNull @Positive Long amountMinor, @NotNull LocalDate dueOn,
                                    @Size(max = 30) String accountRef, @Size(max = 40) String billingPeriod) {}

    @GetMapping("/overview")
    public PipelineViews.Overview overview() {
        return pipeline.overview(CurrentUser.id());
    }

    @GetMapping("/runs")
    public List<PipelineViews.RunView> runs(@RequestParam(required = false) UUID documentId, @RequestParam(defaultValue = "20") int limit) {
        return pipeline.runs(CurrentUser.id(), documentId, limit);
    }

    /** Runs the pipeline again on a document, for example after fixing its type. Never creates a second bill. */
    @PostMapping("/documents/{documentId}/replay")
    public PipelineViews.RunView replay(@PathVariable UUID documentId) {
        return pipeline.replay(CurrentUser.id(), documentId);
    }

    @GetMapping("/issues")
    public List<PipelineViews.IssueView> issues(@RequestParam(required = false) String status) {
        return pipeline.issues(CurrentUser.id(), status);
    }

    @PostMapping("/issues/{id}/resolve")
    @ResponseStatus(HttpStatus.CREATED)
    public PipelineViews.Lineage resolve(@PathVariable UUID id, @Valid @RequestBody CorrectionRequest r) {
        return pipeline.resolve(CurrentUser.id(), id, new PipelineViews.Correction(r.provider(), r.amountMinor(), r.dueOn(), r.accountRef(), r.billingPeriod()));
    }

    @PostMapping("/issues/{id}/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void dismiss(@PathVariable UUID id) {
        pipeline.dismiss(CurrentUser.id(), id);
    }

    @GetMapping("/lineage/bills/{billId}")
    public PipelineViews.Lineage lineage(@PathVariable UUID billId) {
        return pipeline.lineage(CurrentUser.id(), billId);
    }
}
