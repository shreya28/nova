package app.nova.agents.application;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves date and time phrases in a request in plain code, because small local models get date arithmetic
 * wrong (measured: "tomorrow" and "Wednesday" were off by a day, "15 January" landed in the past). The planner is
 * told to copy these values instead of calculating.
 */
public final class DateHints {

    private DateHints() {}

    private static final String MONTHS = "jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec";
    private static final Pattern DAY_MONTH = Pattern.compile("(?i)\\b(\\d{1,2})(?:st|nd|rd|th)?\\s+(" + MONTHS + ")[a-z]*\\b");
    private static final Pattern MONTH_DAY = Pattern.compile("(?i)\\b(" + MONTHS + ")[a-z]*\\s+(\\d{1,2})(?:st|nd|rd|th)?\\b");
    private static final Pattern ISO = Pattern.compile("\\b(\\d{4})-(\\d{2})-(\\d{2})\\b");
    private static final Pattern WEEKDAY = Pattern.compile("(?i)\\b(this\\s+|next\\s+|on\\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\\b");
    private static final Pattern RELATIVE = Pattern.compile("(?i)\\b(day after tomorrow|today|tonight|tomorrow|this week|next week|this weekend|this month|next month)\\b");
    private static final Pattern IN_DAYS = Pattern.compile("(?i)\\bin\\s+(\\d{1,3})\\s+(days?|weeks?)\\b");
    private static final Pattern TIME = Pattern.compile("(?i)\\b(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)\\b|\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b");
    private static final Pattern PART = Pattern.compile("(?i)\\b(morning|afternoon|evening|noon|midday)\\b");
    private static final Pattern DURATION = Pattern.compile("(?i)\\bfor\\s+(an?|one|two|three|\\d{1,3}(?:\\.5)?)\\s*(hours?|hrs?|minutes?|mins?)\\b|\\bfor\\s+half\\s+an\\s+hour\\b");

    private static final DateTimeFormatter ISO_DATE = DateTimeFormatter.ISO_LOCAL_DATE;

    /** One line per phrase found, e.g. {@code "tomorrow" = Tuesday 2026-12-22}. Empty if nothing was found. */
    public static List<String> resolve(String text, ZonedDateTime now) {
        Map<String, String> out = new LinkedHashMap<>();
        LocalDate today = now.toLocalDate();
        Matcher m = RELATIVE.matcher(text);
        while (m.find()) {
            String w = m.group(1).toLowerCase(Locale.ROOT);
            switch (w) {
                case "today", "tonight" -> out.put(m.group(1), day(today) + (w.equals("tonight") ? ", evening 18:00 to 23:00" : ""));
                case "tomorrow" -> out.put(m.group(1), day(today.plusDays(1)));
                case "day after tomorrow" -> out.put(m.group(1), day(today.plusDays(2)));
                case "this week" -> out.put(m.group(1), range(today, today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))));
                case "next week" -> {
                    LocalDate mon = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
                    out.put(m.group(1), range(mon, mon.plusDays(6)));
                }
                case "this weekend" -> {
                    LocalDate sat = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
                    out.put(m.group(1), range(today.getDayOfWeek() == DayOfWeek.SUNDAY ? today : sat, today.getDayOfWeek() == DayOfWeek.SUNDAY ? today : sat.plusDays(1)));
                }
                case "this month" -> out.put(m.group(1), "month " + today.toString().substring(0, 7) + " (" + range(today.withDayOfMonth(1), today.with(TemporalAdjusters.lastDayOfMonth())) + ")");
                default -> {
                    LocalDate first = today.plusMonths(1).withDayOfMonth(1);
                    out.put(m.group(1), "month " + first.toString().substring(0, 7) + " (" + range(first, first.with(TemporalAdjusters.lastDayOfMonth())) + ")");
                }
            }
        }
        m = IN_DAYS.matcher(text);
        while (m.find()) {
            int n = Integer.parseInt(m.group(1));
            out.put(m.group(0), day(m.group(2).toLowerCase(Locale.ROOT).startsWith("week") ? today.plusWeeks(n) : today.plusDays(n)));
        }
        m = WEEKDAY.matcher(text);
        while (m.find()) {
            DayOfWeek dow = DayOfWeek.valueOf(m.group(2).toUpperCase(Locale.ROOT));
            String prefix = m.group(1) == null ? "" : m.group(1).trim().toLowerCase(Locale.ROOT);
            LocalDate d = prefix.equals("this") ? today.with(TemporalAdjusters.nextOrSame(dow)) : today.with(TemporalAdjusters.next(dow));
            if (prefix.equals("next") && d.isBefore(today.plusDays(7))) d = d.plusWeeks(1);
            out.put(m.group(0).trim(), day(d));
        }
        m = DAY_MONTH.matcher(text);
        while (m.find()) out.put(m.group(0), dayMonth(today, m.group(2), m.group(1)));
        m = MONTH_DAY.matcher(text);
        while (m.find()) out.put(m.group(0), dayMonth(today, m.group(1), m.group(2)));
        m = ISO.matcher(text);
        while (m.find()) {
            try {
                out.put(m.group(0), day(LocalDate.parse(m.group(0))));
            } catch (RuntimeException e) {
                // not a real date: leave it to validation
            }
        }
        m = TIME.matcher(text);
        while (m.find()) {
            LocalTime t;
            if (m.group(3) != null) {
                int h = Integer.parseInt(m.group(1));
                if (h < 1 || h > 12) continue;
                h = h % 12 + (m.group(3).equalsIgnoreCase("pm") ? 12 : 0);
                t = LocalTime.of(h, m.group(2) == null ? 0 : Math.min(59, Integer.parseInt(m.group(2))));
            } else {
                t = LocalTime.of(Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)));
            }
            out.put(m.group(0), t.toString());
        }
        m = PART.matcher(text);
        while (m.find()) {
            out.put(m.group(1), switch (m.group(1).toLowerCase(Locale.ROOT)) {
                case "morning" -> "09:00 to 12:00";
                case "afternoon" -> "12:00 to 17:00";
                case "evening" -> "17:00 to 21:00";
                default -> "12:00";
            });
        }
        m = DURATION.matcher(text);
        while (m.find()) {
            if (m.group(1) == null) {
                out.put(m.group(0), "30 minutes");
                continue;
            }
            String n = m.group(1).toLowerCase(Locale.ROOT);
            double v = switch (n) {
                case "a", "an", "one" -> 1;
                case "two" -> 2;
                case "three" -> 3;
                default -> Double.parseDouble(n);
            };
            boolean hours = m.group(2).toLowerCase(Locale.ROOT).startsWith("h");
            long minutes = Math.round(hours ? v * 60 : v);
            if (minutes > 0 && minutes <= 24 * 60) out.put(m.group(0), minutes + " minutes");
        }
        List<String> lines = new ArrayList<>();
        out.forEach((k, v) -> lines.add("\"" + k + "\" = " + v));
        return lines;
    }

    private static String dayMonth(LocalDate today, String month, String day) {
        int mon = MONTHS.replace("|", "").indexOf(month.toLowerCase(Locale.ROOT).substring(0, 3)) / 3 + 1;
        int dom = Integer.parseInt(day);
        if (dom < 1 || dom > 31) return "not a valid date";
        LocalDate d;
        try {
            d = LocalDate.of(today.getYear(), mon, dom);
        } catch (RuntimeException e) {
            return "not a valid date";
        }
        return day(d.isBefore(today) ? d.plusYears(1) : d);
    }

    static String day(LocalDate d) {
        return d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + ISO_DATE.format(d);
    }

    private static String range(LocalDate from, LocalDate to) {
        return "from " + day(from) + " to " + day(to);
    }
}
