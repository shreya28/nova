package app.nova.pipelines.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the pipeline API returns. Refs are "document:&lt;id&gt;", "bill:&lt;id&gt;" or "issue:&lt;id&gt;". */
public final class PipelineViews {

    private PipelineViews() {}

    public record StepView(int seq, String step, String status, String inputRef, String outputRef, String detail, int durationMs) {}

    public record RunView(UUID id, String pipeline, String trigger, String inputRef, String outputRef, String outcome, String detail,
                          Instant startedAt, Integer durationMs, UUID documentId, String documentName, List<StepView> steps) {}

    public record IssueView(UUID id, UUID documentId, String documentName, List<BillExtractor.Issue> reasons, Map<String, Object> extracted,
                            String status, UUID resolvedBillId, Instant createdAt, Instant updatedAt) {}

    public record Overview(int windowDays, long runs, Map<String, Long> byOutcome, Long averageMs, Long p95Ms, long openIssues,
                           List<RunView> recent) {}

    public record BillRef(UUID id, String provider, long amountMinor, LocalDate dueOn, String billingPeriod) {}

    public record DocumentRef(UUID id, String filename, String documentType) {}

    /** Where a bill came from: the source document (null if it was added by hand or the document was deleted) and the runs that made it. */
    public record Lineage(BillRef bill, UUID sourceDocumentId, DocumentRef document, List<RunView> runs) {}

    public record Correction(String provider, long amountMinor, LocalDate dueOn, String accountRef, String billingPeriod) {}
}
