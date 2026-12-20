package app.nova.tasks.domain;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Supported RFC 5545 RRULE subset: FREQ=DAILY|WEEKLY|MONTHLY with optional INTERVAL=1..99. */
public final class Recurrence {

    private static final Pattern RULE = Pattern.compile("^FREQ=(DAILY|WEEKLY|MONTHLY)(?:;INTERVAL=([1-9][0-9]?))?$");

    private Recurrence() {}

    public static boolean isValid(String rule) {
        return rule == null || RULE.matcher(rule).matches();
    }

    /** Next due time after {@code due}, computed in the user's timezone so "every month on the 31st at 9:00" stays sane. */
    public static Instant next(String rule, Instant due, ZoneId zone) {
        Matcher m = RULE.matcher(rule);
        if (!m.matches()) throw new IllegalArgumentException("Unsupported recurrence rule: " + rule);
        int interval = m.group(2) == null ? 1 : Integer.parseInt(m.group(2));
        ZonedDateTime z = due.atZone(zone);
        return switch (m.group(1)) {
            case "DAILY" -> z.plusDays(interval).toInstant();
            case "WEEKLY" -> z.plusWeeks(interval).toInstant();
            default -> z.plusMonths(interval).toInstant();
        };
    }
}
