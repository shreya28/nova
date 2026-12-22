package app.nova.pipelines.application;

import app.nova.documents.application.DocumentService;
import app.nova.documents.domain.Document;
import app.nova.finance.application.FinanceService;
import app.nova.finance.domain.Bill;
import app.nova.identity.application.UserService;
import app.nova.pipelines.application.PipelineViews.BillRef;
import app.nova.pipelines.application.PipelineViews.Correction;
import app.nova.pipelines.application.PipelineViews.DocumentRef;
import app.nova.pipelines.application.PipelineViews.IssueView;
import app.nova.pipelines.application.PipelineViews.Lineage;
import app.nova.pipelines.application.PipelineViews.Overview;
import app.nova.pipelines.application.PipelineViews.RunView;
import app.nova.pipelines.application.PipelineViews.StepView;
import app.nova.pipelines.infrastructure.PipelineStore;
import app.nova.shared.Ids;
import app.nova.shared.error.ApiException;
import app.nova.shared.events.EventPublisher;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The document → bill pipeline: CLASSIFY → EXTRACT → VALIDATE → DEDUPE → PERSIST. Each run and step is recorded
 * (lineage and monitoring). Bills that fail validation go to the review queue with the reasons, never dropped.
 * Safe to replay: a document never produces two bills, and a duplicate event delivery is ignored.
 */
@Service
public class PipelineService {

    public static final String PIPELINE = "document-bill";
    static final Set<String> BILL_TYPES = Set.of("BILL", "INVOICE");
    private static final Logger log = LoggerFactory.getLogger(PipelineService.class);

    public enum Trigger { EVENT, REPLAY, REVIEW }

    private final PipelineStore store;
    private final DocumentService documents;
    private final FinanceService finance;
    private final UserService users;
    private final EventPublisher events;
    private final Clock clock;
    private final JsonMapper json;
    private final MeterRegistry meters;
    private final TransactionTemplate tx;
    private final TransactionTemplate txNew;

    public PipelineService(PipelineStore store, DocumentService documents, FinanceService finance, UserService users, EventPublisher events,
                           Clock clock, JsonMapper json, MeterRegistry meters, PlatformTransactionManager txManager) {
        this.store = store;
        this.documents = documents;
        this.finance = finance;
        this.users = users;
        this.events = events;
        this.clock = clock;
        this.json = json;
        this.meters = meters;
        this.tx = new TransactionTemplate(txManager);
        this.txNew = new TransactionTemplate(txManager);
        this.txNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Runs the pipeline for one document. Returns null when {@code eventId} was already processed (duplicate delivery). */
    public RunView run(UUID userId, UUID documentId, Trigger trigger, UUID eventId) {
        long t0 = System.nanoTime();
        Instant started = clock.instant();
        try {
            RunView v = tx.execute(s -> doRun(userId, documentId, trigger, eventId, t0, started));
            if (v != null) record(v.outcome(), t0);
            return v;
        } catch (RuntimeException e) {
            // The work rolled back; keep a record of the failure so it shows up in monitoring. Kafka retries event runs.
            UUID failedRun = Ids.newId(clock);
            String detail = "Unexpected error (" + e.getClass().getSimpleName() + "). " + (trigger == Trigger.EVENT ? "It will be retried." : "Try again.");
            try {
                txNew.executeWithoutResult(s -> {
                    store.startRun(failedRun, userId, PIPELINE, trigger.name(), null, ref("document", documentId), started);
                    store.addStep(Ids.newId(clock), failedRun, 1, "CLASSIFY", "FAILED", ref("document", documentId), null, detail, ms(t0), started);
                    store.finishRun(failedRun, "FAILED", null, detail, clock.instant(), ms(t0));
                });
            } catch (RuntimeException recordError) {
                log.warn("Could not record the failed pipeline run for document {}: {}", documentId, recordError.getClass().getSimpleName());
            }
            record("FAILED", t0);
            log.warn("Pipeline run failed for document {}: {}", documentId, e.getClass().getSimpleName());
            throw e;
        }
    }

    private RunView doRun(UUID userId, UUID documentId, Trigger trigger, UUID eventId, long t0, Instant started) {
        UUID runId = Ids.newId(clock);
        String docRef = ref("document", documentId);
        if (!store.userExists(userId)) return null; // account deleted after the event was written
        if (!store.startRun(runId, userId, PIPELINE, trigger.name(), eventId, docRef, started)) return null;
        store.lock(documentId);
        Steps steps = new Steps(runId);

        // 1. CLASSIFY
        long s = System.nanoTime();
        Document doc = documents.find(userId, documentId).orElse(null);
        if (doc == null) {
            steps.add("CLASSIFY", "SKIPPED", docRef, null, "The document no longer exists.", s);
            return finish(userId, runId, "SKIPPED", null, "The document no longer exists.", t0);
        }
        String type = doc.getDocumentType();
        if (!BILL_TYPES.contains(type)) {
            String why = "Classified as " + (type == null ? "unknown" : type.toLowerCase().replace('_', ' ')) + ", not a bill.";
            steps.add("CLASSIFY", "SKIPPED", docRef, null, why, s);
            // The user says it isn't a bill after all: an open review for it no longer applies.
            store.openIssueFor(userId, documentId).ifPresent(i -> store.closeIssue(userId, i.id(), "DISMISSED", null, clock.instant()));
            return finish(userId, runId, "SKIPPED", null, why, t0);
        }
        steps.add("CLASSIFY", "OK", docRef, null, "Classified as " + type.toLowerCase()
                + (doc.getTypeConfidence() == null ? "" : " (confidence %.2f)".formatted(doc.getTypeConfidence())) + ".", s);

        // A document that already produced a bill (automatically or after review) never produces another, and never
        // reopens a review: stop here before extracting again.
        s = System.nanoTime();
        Bill fromDoc = finance.billFromDocument(userId, documentId).orElse(null);
        if (fromDoc != null) {
            String why = "A bill from this document is already recorded.";
            steps.add("DEDUPE", "SKIPPED", docRef, ref("bill", fromDoc.getId()), why, s);
            closeOpenIssue(userId, documentId, fromDoc.getId());
            return finish(userId, runId, "DUPLICATE", ref("bill", fromDoc.getId()), why, t0);
        }

        // 2. EXTRACT
        s = System.nanoTime();
        LocalDate today = LocalDate.now(clock.withZone(users.zoneOf(userId)));
        BillExtractor.Result result = BillExtractor.extract(doc.getTextContent(), today);
        BillExtractor.Fields f = result.fields();
        boolean noText = result.issues().stream().anyMatch(i -> i.code().equals("NO_TEXT"));
        steps.add("EXTRACT", noText ? "QUARANTINED" : "OK", docRef, null, noText ? "No readable text." : foundSummary(f), s);

        // 3. VALIDATE
        s = System.nanoTime();
        if (!result.valid()) {
            UUID issueId = quarantine(userId, documentId, runId, result);
            String codes = String.join(", ", result.issues().stream().map(BillExtractor.Issue::code).toList());
            steps.add("VALIDATE", "QUARANTINED", docRef, ref("issue", issueId), "Needs review: " + codes + ".", s);
            events.publish(userId, "document", documentId, "pipeline.needs_review", Map.of("issues", result.issues().size()));
            return finish(userId, runId, "NEEDS_REVIEW", ref("issue", issueId), "Sent for review: " + codes + ".", t0);
        }
        steps.add("VALIDATE", "OK", docRef, null, "All checks passed.", s);

        // 4. DEDUPE
        s = System.nanoTime();
        Bill existing = finance.findDuplicateBill(userId, f.provider(), f.accountRef(), f.billingPeriod()).orElse(null);
        String dupWhy = "The same provider, account and billing period are already recorded.";
        if (existing != null) {
            steps.add("DEDUPE", "SKIPPED", docRef, ref("bill", existing.getId()), dupWhy, s);
            closeOpenIssue(userId, documentId, existing.getId());
            return finish(userId, runId, "DUPLICATE", ref("bill", existing.getId()), dupWhy, t0);
        }
        steps.add("DEDUPE", "OK", docRef, null, "No matching bill recorded yet.", s);

        // 5. PERSIST
        s = System.nanoTime();
        Bill bill = finance.addBill(userId, f.provider(), f.amountMinor(), f.dueOn(), f.accountRef(), f.billingPeriod(), documentId);
        steps.add("PERSIST", "OK", docRef, ref("bill", bill.getId()), "Bill recorded.", s);
        closeOpenIssue(userId, documentId, bill.getId());
        return finish(userId, runId, "BILL_CREATED", ref("bill", bill.getId()), "Bill recorded from the document.", t0);
    }

    // ---------- Review queue ----------

    public List<IssueView> issues(UUID userId, String status) {
        String st = status == null ? "NEEDS_REVIEW" : status;
        if (!Set.of("NEEDS_REVIEW", "RESOLVED", "DISMISSED").contains(st)) throw ApiException.badRequest("Unknown status.");
        List<PipelineStore.IssueRow> rows = store.issues(userId, st, 100);
        Map<UUID, String> names = documents.filenames(userId, rows.stream().map(PipelineStore.IssueRow::documentId).toList());
        return rows.stream().map(r -> issueView(r, names.get(r.documentId()))).toList();
    }

    /** The user corrects a quarantined bill. The corrected fields pass the same checks, then the bill is recorded with its lineage. */
    public Lineage resolve(UUID userId, UUID issueId, Correction c) {
        long t0 = System.nanoTime();
        Instant started = clock.instant();
        LocalDate today = LocalDate.now(clock.withZone(users.zoneOf(userId)));
        String provider = c.provider() == null ? null : c.provider().strip();
        String accountRef = blankToNull(c.accountRef());
        String period = blankToNull(c.billingPeriod()) == null ? null : BillExtractor.normalisePeriod(c.billingPeriod().strip());
        var fields = new BillExtractor.Fields(provider, false, c.amountMinor(), "INR", false, c.dueOn(), accountRef, period);
        List<BillExtractor.Issue> problems = BillExtractor.validate(fields, today);
        if (!problems.isEmpty()) throw ApiException.badRequest(problems.getFirst().message());

        Lineage out = tx.execute(st -> {
            PipelineStore.IssueRow issue = store.issue(userId, issueId).orElseThrow(() -> ApiException.notFound("Review item"));
            store.lock(issue.documentId());
            issue = store.issue(userId, issueId).orElseThrow(() -> ApiException.notFound("Review item"));
            if (!"NEEDS_REVIEW".equals(issue.status())) throw ApiException.conflict("This review item is already closed.");
            if (finance.billFromDocument(userId, issue.documentId()).isPresent()
                    || finance.findDuplicateBill(userId, provider, accountRef, period).isPresent())
                throw ApiException.conflict("This bill is already recorded.");
            UUID runId = Ids.newId(clock);
            String docRef = ref("document", issue.documentId());
            store.startRun(runId, userId, PIPELINE, Trigger.REVIEW.name(), null, docRef, started);
            Steps steps = new Steps(runId);
            long s = System.nanoTime();
            steps.add("REVIEW", "OK", ref("issue", issueId), null, "Details entered or corrected by you.", s);
            s = System.nanoTime();
            Bill bill = finance.addBill(userId, provider, c.amountMinor(), c.dueOn(), accountRef, period, issue.documentId());
            steps.add("PERSIST", "OK", docRef, ref("bill", bill.getId()), "Bill recorded.", s);
            if (!store.closeIssue(userId, issueId, "RESOLVED", bill.getId(), clock.instant()))
                throw ApiException.conflict("This review item is already closed."); // rolls back the bill too
            finish(userId, runId, "BILL_CREATED", ref("bill", bill.getId()), "Bill recorded after review.", t0);
            return lineage(userId, bill);
        });
        record("BILL_CREATED", t0);
        return out;
    }

    public void dismiss(UUID userId, UUID issueId) {
        tx.executeWithoutResult(st -> {
            var issue = store.issue(userId, issueId).orElseThrow(() -> ApiException.notFound("Review item"));
            store.lock(issue.documentId()); // never interleaves with a resolve or a pipeline run on the same document
            if (!store.closeIssue(userId, issueId, "DISMISSED", null, clock.instant())) throw ApiException.conflict("This review item is already closed.");
        });
    }

    // ---------- Lineage and monitoring ----------

    public Lineage lineage(UUID userId, UUID billId) {
        Bill bill = finance.bill(userId, billId).orElseThrow(() -> ApiException.notFound("Bill"));
        return lineage(userId, bill);
    }

    private Lineage lineage(UUID userId, Bill bill) {
        List<RunView> runs = views(userId, store.runsProducing(userId, ref("bill", bill.getId())));
        DocumentRef doc = bill.getSourceDocumentId() == null ? null : documents.find(userId, bill.getSourceDocumentId())
                .map(d -> new DocumentRef(d.getId(), d.getFilename(), d.getDocumentType())).orElse(null);
        return new Lineage(new BillRef(bill.getId(), bill.getProvider(), bill.getAmountMinor(), bill.getDueOn(), bill.getBillingPeriod()),
                bill.getSourceDocumentId(), doc, runs);
    }

    public List<RunView> runs(UUID userId, UUID documentId, int limit) {
        return views(userId, store.runs(userId, documentId == null ? null : ref("document", documentId), Math.clamp(limit, 1, 100)));
    }

    public Overview overview(UUID userId) {
        int days = 30;
        Instant since = clock.instant().minus(Duration.ofDays(days));
        Map<String, Long> counts = store.outcomeCounts(userId, since);
        long[] d = store.durations(userId, since);
        return new Overview(days, counts.values().stream().mapToLong(Long::longValue).sum(), counts, d[0] < 0 ? null : d[0], d[1] < 0 ? null : d[1],
                store.openIssueCount(userId), runs(userId, null, 10));
    }

    public RunView replay(UUID userId, UUID documentId) {
        documents.get(userId, documentId); // 404 for someone else's document
        return run(userId, documentId, Trigger.REPLAY, null);
    }

    // ---------- helpers ----------

    private UUID quarantine(UUID userId, UUID documentId, UUID runId, BillExtractor.Result r) {
        String reasons = json.writeValueAsString(r.issues());
        String extracted = json.writeValueAsString(extractedMap(r.fields()));
        var open = store.openIssueFor(userId, documentId);
        if (open.isPresent() && store.updateIssue(open.get().id(), runId, reasons, extracted, clock.instant())) return open.get().id();
        UUID id = Ids.newId(clock);
        store.insertIssue(id, userId, documentId, runId, reasons, extracted, clock.instant());
        return id;
    }

    private void closeOpenIssue(UUID userId, UUID documentId, UUID billId) {
        store.openIssueFor(userId, documentId).ifPresent(i -> store.closeIssue(userId, i.id(), "RESOLVED", billId, clock.instant()));
    }

    private RunView finish(UUID userId, UUID runId, String outcome, String outputRef, String detail, long t0) {
        store.finishRun(runId, outcome, outputRef, detail, clock.instant(), ms(t0));
        return views(userId, List.of(store.run(userId, runId).orElseThrow())).getFirst();
    }

    private List<RunView> views(UUID userId, List<PipelineStore.RunRow> rows) {
        Map<UUID, List<PipelineStore.StepRow>> steps = store.steps(rows.stream().map(PipelineStore.RunRow::id).toList());
        Set<UUID> docIds = new HashSet<>();
        for (var r : rows) {
            UUID d = idOf(r.inputRef(), "document");
            if (d != null) docIds.add(d);
        }
        Map<UUID, String> names = documents.filenames(userId, docIds);
        List<RunView> out = new ArrayList<>();
        for (var r : rows) {
            UUID d = idOf(r.inputRef(), "document");
            out.add(new RunView(r.id(), r.pipeline(), r.trigger(), r.inputRef(), r.outputRef(), r.outcome(), r.detail(), r.startedAt(), r.durationMs(),
                    d, d == null ? null : names.get(d), steps.getOrDefault(r.id(), List.of()).stream()
                    .map(x -> new StepView(x.seq(), x.step(), x.status(), x.inputRef(), x.outputRef(), x.detail(), x.durationMs())).toList()));
        }
        return out;
    }

    private IssueView issueView(PipelineStore.IssueRow r, String name) {
        List<BillExtractor.Issue> reasons = json.readValue(r.reasonsJson(), new TypeReference<List<BillExtractor.Issue>>() {});
        Map<String, Object> extracted = json.readValue(r.extractedJson(), new TypeReference<Map<String, Object>>() {});
        return new IssueView(r.id(), r.documentId(), name, reasons, extracted, r.status(), r.resolvedBillId(), r.createdAt(), r.updatedAt());
    }

    private static Map<String, Object> extractedMap(BillExtractor.Fields f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("provider", f.provider());
        m.put("providerGuessed", f.providerGuessed());
        m.put("amountMinor", f.amountMinor());
        m.put("currency", f.currency());
        m.put("currencyAssumed", f.currencyAssumed());
        m.put("dueOn", f.dueOn() == null ? null : f.dueOn().toString());
        m.put("accountRef", f.accountRef());
        m.put("billingPeriod", f.billingPeriod());
        return m;
    }

    /** Names the fields found, never their values: step details are shown in monitoring and must not carry bill contents. */
    static String foundSummary(BillExtractor.Fields f) {
        List<String> found = new ArrayList<>();
        if (f.provider() != null) found.add(f.providerGuessed() ? "provider (from the heading)" : "provider");
        if (f.amountMinor() != null) found.add(f.currencyAssumed() ? "amount (currency assumed ₹)" : "amount");
        if (f.dueOn() != null) found.add("due date");
        if (f.accountRef() != null) found.add("account number");
        if (f.billingPeriod() != null) found.add("billing period");
        return found.isEmpty() ? "No bill fields found." : "Found " + String.join(", ", found) + ".";
    }

    private void record(String outcome, long t0) {
        meters.counter("nova.pipeline.runs", "pipeline", PIPELINE, "outcome", outcome).increment();
        Timer.builder("nova.pipeline.duration").tag("pipeline", PIPELINE).register(meters).record(Duration.ofNanos(System.nanoTime() - t0));
    }

    static String ref(String kind, UUID id) {
        return kind + ":" + id;
    }

    static UUID idOf(String ref, String kind) {
        if (ref == null || !ref.startsWith(kind + ":")) return null;
        try {
            return UUID.fromString(ref.substring(kind.length() + 1));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static int ms(long t0) {
        return (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - t0) / 1_000_000);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private final class Steps {
        private final UUID runId;
        private int seq;

        Steps(UUID runId) {
            this.runId = runId;
        }

        void add(String step, String status, String inputRef, String outputRef, String detail, long startNanos) {
            store.addStep(Ids.newId(clock), runId, ++seq, step, status, inputRef, outputRef, detail, ms(startNanos), clock.instant());
        }
    }
}
