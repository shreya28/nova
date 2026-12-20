package app.nova.tasks.application;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Deterministic natural-language task parsing (no AI): "Pay rent tomorrow 9am !high every month ~30m".
 * Recognises dates (today, tomorrow, weekdays, next week, "in N days", ISO dates, "25 Dec"), times, priority,
 * recurrence and duration. Phase 5 adds an optional AI pass for phrasing this cannot handle.
 */
@Component
public class TaskTextParser {

    public record ParsedTask(String title, ZonedDateTime dueAt, Integer priority, String recurrenceRule, Integer estimatedMinutes) {}

    private static final Pattern PRIORITY = Pattern.compile("(?i)(?:^|\\s)(?:!(high|urgent|medium|low)|\\bp([1-4]))\\b");
    private static final Pattern RECUR = Pattern.compile("(?i)\\b(?:every\\s+(?:(\\d{1,2}|other)\\s+)?(days?|weeks?|months?)|(daily|weekly|monthly))\\b");
    private static final Pattern DURATION = Pattern.compile("(?i)(?:^|\\s)~\\s*(\\d{1,4})\\s*(m|min|mins|h|hr|hrs|hours?)\\b");
    private static final Pattern TIME = Pattern.compile("(?i)\\b(?:at\\s+)?(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)\\b|\\bat\\s+(\\d{1,2}):(\\d{2})\\b");
    private static final Pattern IN_DAYS = Pattern.compile("(?i)\\bin\\s+(\\d{1,3})\\s+days?\\b");
    private static final Pattern ISO = Pattern.compile("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b");
    private static final Pattern DAY_MONTH = Pattern.compile("(?i)\\b(?:on\\s+)?(\\d{1,2})\\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\b");
    private static final Pattern WEEKDAY = Pattern.compile("(?i)\\b(?:on\\s+)?(next\\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b");
    private static final Pattern RELATIVE = Pattern.compile("(?i)\\b(today|tonight|tomorrow|next\\s+week)\\b");

    public ParsedTask parse(String input, ZonedDateTime now) {
        String text = " " + input.trim() + " ";
        Integer priority = null;
        String rule = null;
        Integer minutes = null;
        LocalDate date = null;
        LocalTime time = null;
        ZoneId zone = now.getZone();

        Matcher m = PRIORITY.matcher(text);
        if (m.find()) {
            priority = m.group(1) != null ? switch (m.group(1).toLowerCase(Locale.ROOT)) {
                case "high", "urgent" -> 1;
                case "medium" -> 2;
                default -> 4;
            } : Integer.parseInt(m.group(2));
            text = cut(text, m);
        }
        m = RECUR.matcher(text);
        if (m.find()) {
            String unit = (m.group(2) != null ? m.group(2) : m.group(3)).toLowerCase(Locale.ROOT);
            rule = unit.startsWith("day") || unit.equals("daily") ? "FREQ=DAILY" : unit.startsWith("week") ? "FREQ=WEEKLY" : "FREQ=MONTHLY";
            String n = m.group(1);
            int interval = n == null ? 1 : n.equalsIgnoreCase("other") ? 2 : Integer.parseInt(n);
            if (interval > 1 && interval <= 99) rule += ";INTERVAL=" + interval;
            text = cut(text, m);
        }
        m = DURATION.matcher(text);
        if (m.find()) {
            int n = Integer.parseInt(m.group(1));
            minutes = m.group(2).toLowerCase(Locale.ROOT).startsWith("h") ? n * 60 : n;
            text = cut(text, m);
        }
        m = TIME.matcher(text);
        if (m.find()) {
            if (m.group(1) != null) {
                int h = Integer.parseInt(m.group(1)) % 12;
                if (m.group(3).equalsIgnoreCase("pm")) h += 12;
                time = LocalTime.of(h, m.group(2) == null ? 0 : Integer.parseInt(m.group(2)));
            } else {
                time = LocalTime.of(Math.min(23, Integer.parseInt(m.group(4))), Math.min(59, Integer.parseInt(m.group(5))));
            }
            text = cut(text, m);
        }
        LocalDate today = now.toLocalDate();
        if ((m = IN_DAYS.matcher(text)).find()) {
            date = today.plusDays(Integer.parseInt(m.group(1)));
            text = cut(text, m);
        } else if ((m = ISO.matcher(text)).find()) {
            date = LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
            text = cut(text, m);
        } else if ((m = DAY_MONTH.matcher(text)).find()) {
            int month = "janfebmaraprmayjunjulaugsepoctnovdec".indexOf(m.group(2).toLowerCase(Locale.ROOT).substring(0, 3)) / 3 + 1;
            LocalDate d = LocalDate.of(today.getYear(), month, Math.min(Integer.parseInt(m.group(1)), 28 + (month == 2 ? 0 : 3)));
            date = d.isBefore(today) ? d.plusYears(1) : d;
            text = cut(text, m);
        } else if ((m = RELATIVE.matcher(text)).find()) {
            String w = m.group(1).toLowerCase(Locale.ROOT);
            date = switch (w) {
                case "today" -> today;
                case "tonight" -> { if (time == null) time = LocalTime.of(20, 0); yield today; }
                case "tomorrow" -> today.plusDays(1);
                default -> today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
            };
            text = cut(text, m);
        } else if ((m = WEEKDAY.matcher(text)).find()) {
            DayOfWeek dow = DayOfWeek.valueOf(m.group(2).toUpperCase(Locale.ROOT));
            date = today.with(TemporalAdjusters.next(dow));
            if (m.group(1) != null && date.isBefore(today.plusDays(7))) date = date.plusWeeks(1);
            text = cut(text, m);
        }
        ZonedDateTime due = null;
        if (date != null || time != null) {
            LocalDate d = date != null ? date : (time.isAfter(now.toLocalTime()) ? today : today.plusDays(1));
            due = ZonedDateTime.of(d, time != null ? time : LocalTime.of(18, 0), zone);
        }
        String title = text.replaceAll("\\s+(by|on|at|due)\\s*$", " ").replaceAll("\\s{2,}", " ").trim();
        if (title.isEmpty()) title = input.trim();
        return new ParsedTask(title, due, priority, rule, minutes);
    }

    private static String cut(String text, Matcher m) {
        return text.substring(0, m.start()) + " " + text.substring(m.end());
    }
}
