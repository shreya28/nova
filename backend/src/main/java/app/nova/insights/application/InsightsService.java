package app.nova.insights.application;

import app.nova.finance.application.FinanceService;
import app.nova.finance.domain.FinanceTransaction;
import app.nova.identity.application.UserService;
import app.nova.insights.application.InsightViews.AnomalyReport;
import app.nova.insights.application.InsightViews.AnomalyView;
import app.nova.insights.application.InsightViews.ForecastView;
import app.nova.insights.application.InsightViews.Method;
import app.nova.insights.application.InsightViews.ModelStatus;
import app.nova.insights.application.InsightViews.TaskSuggestion;
import app.nova.insights.application.InsightViews.WhatIf;
import app.nova.insights.infrastructure.InsightsStore;
import app.nova.insights.infrastructure.MlClient;
import app.nova.shared.Inr;
import app.nova.shared.error.ApiException;
import app.nova.tasks.application.TaskService;
import app.nova.tasks.domain.Task;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Predictions from the user's own data. The ML service is asked first; if it is switched off, unreachable or
 * says a model isn't good enough yet, a plain rule is used and labelled as such.
 */
@Service
public class InsightsService {

    static final int TASK_HISTORY = 5000;
    static final int EXPENSE_HISTORY = 20000;
    static final int RECENT_DAYS = 60;
    static final int SUGGESTIONS_PER_MINUTE = 60;
    static final Map<String, String> LABELS = new LinkedHashMap<>();
    static {
        LABELS.put("task-priority", "Priority suggestions");
        LABELS.put("task-duration", "Time estimates");
        LABELS.put("spending-anomalies", "Unusual spending");
        LABELS.put("spending-forecast", "Month-end forecast");
    }
    private static final Pattern URGENT = Pattern.compile("(?iu)\\b(urgent|urgently|asap|immediately|critical|deadline)\\b");
    private static final int[] NICE = {5, 10, 15, 20, 25, 30, 45, 60, 75, 90, 120, 150, 180, 240, 300, 360, 480};

    private final TaskService tasks;
    private final FinanceService finance;
    private final UserService users;
    private final MlClient ml;
    private final InsightsStore store;
    private final JsonMapper json;
    private final Clock clock;
    private final Map<UUID, Deque<Instant>> recent = new ConcurrentHashMap<>();

    public InsightsService(TaskService tasks, FinanceService finance, UserService users, MlClient ml, InsightsStore store,
                           JsonMapper json, Clock clock) {
        this.tasks = tasks;
        this.finance = finance;
        this.users = users;
        this.ml = ml;
        this.store = store;
        this.json = json;
        this.clock = clock;
    }

    public boolean mlEnabled() {
        return ml.enabled();
    }

    // ---------------------------------------------------------------- task suggestions

    public TaskSuggestion suggestTask(UUID userId, String title, Instant dueAt) {
        if (title == null || title.isBlank()) throw ApiException.badRequest("Give the task a title.");
        if (title.length() > 200) throw ApiException.badRequest("Task titles can be up to 200 characters.");
        throttle(userId);
        Instant now = clock.instant();
        List<Task> history = tasks.list(userId, null, null, null, null, false, null,
                PageRequest.of(0, TASK_HISTORY, Sort.by(Sort.Direction.DESC, "createdAt"))).getContent();

        List<Map<String, Object>> examples = new ArrayList<>(history.size());
        for (Task t : history) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("title", t.getTitle());
            e.put("dueInDays", t.getDueAt() == null ? null : days(t.getCreatedAt(), t.getDueAt()));
            e.put("priority", t.getPriority());
            e.put("estimatedMinutes", t.getEstimatedMinutes());
            examples.add(e);
        }
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("title", title.trim());
        item.put("dueInDays", dueAt == null ? null : days(now, dueAt));
        Map<String, Object> body = Map.of("history", examples, "items", List.of(item));

        Integer priority = null; Method pMethod = null; Double confidence = null; String pWhy = null;
        Integer minutes = null; Method mMethod = null; String mWhy = null;
        try {
            JsonNode p = ml.post("/v1/predict/task-priority", body);
            record(userId, p, p.path("status").asString(""), p.path("metrics"));
            if ("TRAINED".equals(p.path("status").asString("")) && p.path("predictions").size() == 1) {
                JsonNode pred = p.path("predictions").get(0);
                priority = pred.path("priority").asInt();
                confidence = pred.path("confidence").asDouble();
                pMethod = Method.ML;
                JsonNode m = p.path("metrics");
                pWhy = "Learned from your " + p.path("trainedOn").asInt() + " tasks: right " + pct(m.path("accuracy").asDouble())
                        + " of the time on tasks it hadn't seen, against " + pct(m.path("baselineAccuracy").asDouble())
                        + " for always guessing your usual priority.";
            }
            JsonNode d = ml.post("/v1/predict/task-duration", body);
            record(userId, d, d.path("status").asString(""), d.path("metrics"));
            if ("TRAINED".equals(d.path("status").asString("")) && d.path("predictions").size() == 1) {
                minutes = d.path("predictions").get(0).path("minutes").asInt();
                mMethod = Method.ML;
                JsonNode m = d.path("metrics");
                mWhy = "Learned from " + d.path("trainedOn").asInt() + " of your estimates: typically off by "
                        + Math.round(m.path("maeMinutes").asDouble()) + " min, against " + Math.round(m.path("baselineMaeMinutes").asDouble())
                        + " min for always suggesting your usual estimate.";
            }
        } catch (MlClient.Unavailable ignored) {
            // fall through to rules
        }
        if (priority == null) {
            if (URGENT.matcher(title).find()) {
                priority = 1; pMethod = Method.RULES; pWhy = "The title says it's urgent.";
            } else if (dueAt != null && Duration.between(now, dueAt).toHours() < 24) {
                priority = 2; pMethod = Method.RULES; pWhy = dueAt.isBefore(now) ? "It's already overdue." : "It's due within a day.";
            }
        }
        if (minutes == null) {
            List<Integer> estimates = history.stream().map(Task::getEstimatedMinutes).filter(m -> m != null).sorted().toList();
            if (estimates.size() >= 3) {
                minutes = nice(estimates.get(estimates.size() / 2));
                mMethod = Method.RULES;
                mWhy = "Your usual estimate (the middle of your " + estimates.size() + " estimates).";
            }
        }
        return new TaskSuggestion(priority, pMethod, confidence, pWhy, minutes, mMethod, mWhy);
    }

    // ---------------------------------------------------------------- spending

    private List<FinanceTransaction> expenses(UUID userId, LocalDate from, LocalDate to) {
        return finance.search(userId, from, to, null, PageRequest.of(0, EXPENSE_HISTORY)).getContent().stream()
                .filter(t -> t.getDirection() == FinanceTransaction.Direction.EXPENSE).toList();
    }

    public AnomalyReport anomalies(UUID userId) {
        LocalDate today = finance.today(userId);
        LocalDate scoreFrom = today.minusDays(RECENT_DAYS);
        List<FinanceTransaction> all = expenses(userId, today.minusMonths(24), today);
        Map<UUID, FinanceTransaction> byId = all.stream().collect(Collectors.toMap(FinanceTransaction::getId, t -> t));
        Set<UUID> dismissed = store.dismissed(userId);

        List<Map<String, Object>> rows = new ArrayList<>(all.size());
        for (FinanceTransaction t : all) {
            rows.add(Map.of("id", t.getId().toString(), "date", t.getOccurredOn().toString(),
                    "amountMinor", t.getAmountMinor(), "category", t.getCategory()));
        }
        try {
            JsonNode res = ml.post("/v1/detect/spending-anomalies", Map.of("transactions", rows, "scoreFrom", scoreFrom.toString()));
            String status = res.path("status").asString("");
            record(userId, res, status, null);
            if (!"TRAINED".equals(status)) {
                // No model good enough yet: use the plain rule, and say why.
                String why = res.path("reason").asString("");
                return ruleAnomalies(all, scoreFrom, dismissed, (why.isEmpty() ? "" : why + " ") + RULE_NOTE);
            }
            List<AnomalyView> items = new ArrayList<>();
            for (JsonNode a : res.path("anomalies")) {
                UUID id;
                try {
                    id = UUID.fromString(a.path("id").asString());
                } catch (IllegalArgumentException e) {
                    continue; // never one of ours
                }
                FinanceTransaction t = byId.get(id);
                if (t == null || dismissed.contains(id)) continue;
                long typical = a.path("categoryMedianMinor").asLong();
                double ratio = a.path("ratio").asDouble();
                String why = "NEW_CATEGORY_LARGE".equals(a.path("reason").asString(""))
                        ? "A large first spend in “" + t.getCategory() + "” (" + Inr.format(t.getAmountMinor()) + ")."
                        : Inr.format(t.getAmountMinor()) + " is " + times(ratio) + " your usual " + t.getCategory() + " spend (" + Inr.format(typical) + ").";
                items.add(new AnomalyView(id, t.getOccurredOn(), t.getDescription(), t.getCategory(), t.getAmountMinor(), ratio, typical, why));
            }
            return new AnomalyReport(Method.ML, status, "Learned from your " + res.path("trainedOn").asInt()
                    + " expenses over the last 2 years; checking the last " + RECENT_DAYS + " days.", items);
        } catch (MlClient.Unavailable e) {
            return ruleAnomalies(all, scoreFrom, dismissed, "The ML service isn't available. " + RULE_NOTE);
        }
    }

    /** Fallback: at least 3× the median amount of a category with 5+ expenses. */
    private static final String RULE_NOTE = "Using a simple rule: at least 3× your usual amount for a category with 5 or more expenses.";

    private AnomalyReport ruleAnomalies(List<FinanceTransaction> all, LocalDate scoreFrom, Set<UUID> dismissed, String note) {
        Map<String, List<Long>> byCat = new HashMap<>();
        for (FinanceTransaction t : all) byCat.computeIfAbsent(t.getCategory().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(t.getAmountMinor());
        List<AnomalyView> items = new ArrayList<>();
        for (FinanceTransaction t : all) {
            if (t.getOccurredOn().isBefore(scoreFrom) || dismissed.contains(t.getId())) continue;
            List<Long> amounts = byCat.get(t.getCategory().toLowerCase(Locale.ROOT));
            if (amounts.size() < 5) continue;
            long median = median(amounts);
            double ratio = median == 0 ? 0 : (double) t.getAmountMinor() / median;
            if (ratio >= 3) {
                items.add(new AnomalyView(t.getId(), t.getOccurredOn(), t.getDescription(), t.getCategory(), t.getAmountMinor(),
                        Math.round(ratio * 100) / 100.0, median, Inr.format(t.getAmountMinor()) + " is " + times(ratio)
                        + " your usual " + t.getCategory() + " spend (" + Inr.format(median) + ")."));
            }
        }
        items.sort((a, b) -> Double.compare(b.ratio(), a.ratio()));
        return new AnomalyReport(Method.RULES, "RULES", note,
                items.size() > 20 ? items.subList(0, 20) : items);
    }

    public ForecastView forecast(UUID userId) {
        LocalDate today = finance.today(userId);
        LocalDate from = YearMonth.from(today).minusMonths(12).atDay(1);
        Map<LocalDate, Long> daily = new TreeMap<>();
        for (FinanceTransaction t : expenses(userId, from, today)) daily.merge(t.getOccurredOn(), t.getAmountMinor(), Long::sum);
        List<Map<String, Object>> rows = daily.entrySet().stream()
                .map(e -> Map.<String, Object>of("date", e.getKey().toString(), "amountMinor", e.getValue())).toList();
        try {
            JsonNode res = ml.post("/v1/forecast/spending", Map.of("daily", rows, "asOf", today.toString()));
            String approach = res.path("method").asString("");
            JsonNode bt = res.path("backtest");
            record(userId, res, approach, bt.isObject() ? bt : null);
            return new ForecastView(res.path("month").asString(), res.path("spentMinor").asLong(), res.path("forecastMinor").asLong(),
                    res.path("lowMinor").asLong(), res.path("highMinor").asLong(),
                    // The service's own run-rate fallback is a rule, not a learned pattern.
                    "SEASONAL_RATIO".equals(approach) ? Method.ML : Method.RULES, approach, res.path("reason").asString(""),
                    res.path("historyMonths").asInt(),
                    bt.isObject() ? bt.path("mape").asDouble() : null, bt.isObject() ? bt.path("runRateMape").asDouble() : null,
                    bt.isObject() ? bt.path("points").asInt() : null);
        } catch (MlClient.Unavailable e) {
            YearMonth month = YearMonth.from(today);
            long spent = daily.entrySet().stream().filter(x -> YearMonth.from(x.getKey()).equals(month)).mapToLong(Map.Entry::getValue).sum();
            long projected = Math.round((double) spent / today.getDayOfMonth() * month.lengthOfMonth());
            return new ForecastView(month.toString(), spent, projected, spent, projected, Method.RULES, "RUN_RATE",
                    "The ML service isn't available, so this projects this month's daily rate.", 0, null, null, null);
        }
    }

    /** "If I changed my X spending by N%": based on the average of the last 3 complete months. */
    public WhatIf whatIf(UUID userId, String category, int changePercent) {
        if (changePercent < -100 || changePercent > 500) throw new IllegalArgumentException("The change must be between -100% and +500%.");
        LocalDate today = finance.today(userId);
        YearMonth thisMonth = YearMonth.from(today);
        LocalDate from = thisMonth.minusMonths(3).atDay(1);
        LocalDate to = thisMonth.atDay(1).minusDays(1);
        List<FinanceTransaction> list = expenses(userId, from, to);
        Map<String, String> names = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        list.forEach(t -> names.putIfAbsent(t.getCategory(), t.getCategory()));
        String match = names.get(category == null ? "" : category.trim());
        if (match == null) {
            throw new IllegalArgumentException(names.isEmpty() ? "There's no spending in the last 3 complete months to compare."
                    : "No spending in “" + category + "” in the last 3 complete months. Categories: " + String.join(", ", names.values()) + ".");
        }
        long total = list.stream().filter(t -> t.getCategory().equalsIgnoreCase(match)).mapToLong(FinanceTransaction::getAmountMinor).sum();
        // Average over the months that have any spending recorded, so a new user isn't divided by 3.
        int months = (int) Math.max(1, list.stream().map(t -> YearMonth.from(t.getOccurredOn())).distinct().count());
        long avg = Math.round((double) total / months);
        long monthly = Math.round(avg * changePercent / 100.0);
        return new WhatIf(match, months, avg, changePercent, monthly, monthly * 12);
    }

    // ---------------------------------------------------------------- model status

    public List<ModelStatus> models(UUID userId) {
        Map<String, InsightsStore.EvaluationRow> rows = new HashMap<>();
        for (var r : store.evaluations(userId)) rows.put(r.model(), r);
        List<ModelStatus> out = new ArrayList<>();
        LABELS.forEach((model, label) -> {
            var r = rows.get(model);
            if (r == null) {
                out.add(new ModelStatus(model, label, "NOT_EVALUATED", 0, null, "Not evaluated yet.", null));
            } else {
                @SuppressWarnings("unchecked")
                Map<String, Object> metrics = r.metricsJson() == null ? null : json.readValue(r.metricsJson(), Map.class);
                out.add(new ModelStatus(model, label, r.status(), r.trainedOn(), metrics, r.reason(), r.evaluatedAt()));
            }
        });
        return out;
    }

    public void dismiss(UUID userId, UUID transactionId) {
        if (!store.dismiss(userId, transactionId, clock.instant())) throw ApiException.notFound("Transaction");
    }

    // ---------------------------------------------------------------- helpers

    /** Must match the check constraint on model_evaluation.status. */
    private static final Set<String> RECORDABLE = Set.of("TRAINED", "INSUFFICIENT_DATA", "BELOW_BASELINE", "SEASONAL_RATIO", "RUN_RATE");

    private void record(UUID userId, JsonNode res, String status, JsonNode metrics) {
        String model = res.path("model").asString("");
        if (!LABELS.containsKey(model) || !RECORDABLE.contains(status)) return;
        String version = res.path("version").asString("?");
        if (version.length() > 20) version = version.substring(0, 20);
        String reason = res.path("reason").asString("");
        store.saveEvaluation(userId, model, version, status, res.path("trainedOn").asInt(res.path("historyMonths").asInt(0)),
                metrics == null || metrics.isNull() || metrics.isMissingNode() ? null : json.writeValueAsString(metrics),
                reason.length() > 500 ? reason.substring(0, 500) : reason, clock.instant());
    }

    private void throttle(UUID userId) {
        Instant now = clock.instant();
        Deque<Instant> q = recent.computeIfAbsent(userId, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && q.peekFirst().isBefore(now.minus(Duration.ofMinutes(1)))) q.pollFirst();
            if (q.size() >= SUGGESTIONS_PER_MINUTE) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "rate-limited", "Too many suggestions in a minute. Wait a moment.");
            q.addLast(now);
        }
    }

    private static double days(Instant from, Instant to) {
        double d = Duration.between(from, to).toMinutes() / 1440.0;
        return Math.max(-3650, Math.min(3650, Math.round(d * 10) / 10.0));
    }

    static int nice(int minutes) {
        int best = NICE[0];
        for (int n : NICE) if (Math.abs(n - minutes) < Math.abs(best - minutes)) best = n;
        return minutes > NICE[NICE.length - 1] ? minutes : best;
    }

    private static long median(List<Long> values) {
        List<Long> s = values.stream().sorted().toList();
        int n = s.size();
        return n % 2 == 1 ? s.get(n / 2) : (s.get(n / 2 - 1) + s.get(n / 2)) / 2;
    }

    private static String pct(double v) {
        return Math.round(v * 100) + "%";
    }

    private static String times(double ratio) {
        return (ratio >= 10 ? String.valueOf(Math.round(ratio)) : String.format(Locale.ROOT, "%.1f", ratio)) + "×";
    }
}
