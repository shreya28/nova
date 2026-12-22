package app.nova.insights.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the Insights API returns. "method" always says whether a learned model or a plain rule produced it. */
public final class InsightViews {

    private InsightViews() {}

    public enum Method { ML, RULES }

    public record ModelStatus(String model, String label, String status, int trainedOn, Map<String, Object> metrics,
                              String reason, Instant evaluatedAt) {}

    public record TaskSuggestion(Integer priority, Method priorityMethod, Double priorityConfidence, String priorityWhy,
                                 Integer minutes, Method minutesMethod, String minutesWhy) {}

    public record AnomalyView(UUID transactionId, LocalDate date, String description, String category, long amountMinor,
                              double ratio, long typicalMinor, String why) {}

    public record AnomalyReport(Method method, String status, String note, List<AnomalyView> items) {}

    public record ForecastView(String month, long spentMinor, long forecastMinor, long lowMinor, long highMinor,
                               Method method, String approach, String note, int historyMonths,
                               Double backtestMape, Double runRateMape, Integer backtestPoints) {}

    public record WhatIf(String category, int months, long averageMonthlyMinor, int changePercent,
                         long monthlyDifferenceMinor, long yearlyDifferenceMinor) {}

    public record WorkloadDay(LocalDate date, int tasksDue, int estimatedTaskMinutes, int unestimatedTasks,
                              int eventMinutes, int freeMinutes, int lateEvents, boolean overloaded) {}

    public record Workload(LocalDate from, LocalDate to, List<WorkloadDay> days, int overdueTasks, String note) {}

    public record Patterns(int completedLast90Days, Map<String, Integer> byWeekday, Map<String, Integer> byPartOfDay,
                           Double onTimeRate, int completedWithDueDate, String busiestWeekday, String busiestPartOfDay,
                           String note) {}

    public record Overview(boolean mlEnabled, ForecastView forecast, AnomalyReport anomalies, Workload workload,
                           List<ModelStatus> models) {}
}
