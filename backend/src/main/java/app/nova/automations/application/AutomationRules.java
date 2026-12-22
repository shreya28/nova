package app.nova.automations.application;

import app.nova.shared.error.ApiException;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What an automation may react to, which facts it can test, and the actions it can take. Everything is checked when
 * an automation is saved, so the engine never meets an automation it can't run. Actions stay inside NOVA.
 */
public final class AutomationRules {

    public enum FieldType { TEXT, NUMBER, BOOLEAN }

    public record Condition(String field, String op, Object value) {}

    /** The facts each trigger provides (for conditions and {placeholders}). Amounts are in rupees for conditions. */
    public static final Map<String, Map<String, FieldType>> TRIGGER_FIELDS = new LinkedHashMap<>();
    static {
        TRIGGER_FIELDS.put("finance.bill_created", fields("provider", FieldType.TEXT, "amount", FieldType.NUMBER, "dueOn", FieldType.TEXT,
                "fromDocument", FieldType.BOOLEAN));
        TRIGGER_FIELDS.put("task.created", fields("title", FieldType.TEXT, "priority", FieldType.NUMBER, "dueOn", FieldType.TEXT));
        TRIGGER_FIELDS.put("calendar.event_created", fields("title", FieldType.TEXT, "location", FieldType.TEXT, "startsOn", FieldType.TEXT,
                "startsAt", FieldType.TEXT));
        TRIGGER_FIELDS.put("document.uploaded", fields("filename", FieldType.TEXT, "documentType", FieldType.TEXT));
        TRIGGER_FIELDS.put("pipeline.needs_review", fields("filename", FieldType.TEXT));
    }
    /** Facts available to scheduled automations. */
    public static final Map<String, FieldType> SCHEDULE_FIELDS = fields("date", FieldType.TEXT, "weekday", FieldType.TEXT);

    public static final Set<String> ACTIONS = Set.of("CREATE_TASK", "NOTIFY", "BRIEFING");
    private static final Map<FieldType, Set<String>> OPS = Map.of(
            FieldType.TEXT, Set.of("equals", "contains"),
            FieldType.NUMBER, Set.of("gte", "lte", "equals"),
            FieldType.BOOLEAN, Set.of("equals"));
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-zA-Z]+)}");
    static final int MAX_CONDITIONS = 5;

    private AutomationRules() {}

    public static Map<String, FieldType> fieldsFor(String triggerType, String triggerEvent) {
        if ("SCHEDULE".equals(triggerType)) return SCHEDULE_FIELDS;
        Map<String, FieldType> f = TRIGGER_FIELDS.get(triggerEvent);
        if (f == null) throw ApiException.badRequest("Unknown trigger. Choose one of: " + String.join(", ", TRIGGER_FIELDS.keySet()) + ".");
        return f;
    }

    /** Checks an automation definition; throws 400 with a plain explanation of the first problem. */
    public static void validate(String triggerType, String triggerEvent, LocalTime scheduleTime, List<Condition> conditions,
                                String actionType, Map<String, Object> params) {
        if (!"EVENT".equals(triggerType) && !"SCHEDULE".equals(triggerType)) throw ApiException.badRequest("The trigger must be an event or a daily time.");
        if ("EVENT".equals(triggerType) && scheduleTime != null) throw ApiException.badRequest("An event trigger has no time.");
        if ("SCHEDULE".equals(triggerType) && (scheduleTime == null || triggerEvent != null))
            throw ApiException.badRequest("A daily trigger needs a time and no event.");
        Map<String, FieldType> fields = fieldsFor(triggerType, triggerEvent);
        if (conditions.size() > MAX_CONDITIONS) throw ApiException.badRequest("Use at most " + MAX_CONDITIONS + " conditions.");
        for (Condition c : conditions) {
            if (c == null || c.field() == null || c.op() == null) throw ApiException.badRequest("Each condition needs a field, a test and a value.");
            FieldType t = fields.get(c.field());
            if (t == null) throw ApiException.badRequest("\"" + c.field() + "\" can't be tested for this trigger.");
            if (!OPS.get(t).contains(c.op())) throw ApiException.badRequest("\"" + c.op() + "\" doesn't work with " + c.field() + ".");
            switch (t) {
                case NUMBER -> { if (!(c.value() instanceof Number)) throw ApiException.badRequest(c.field() + " must be compared with a number."); }
                case BOOLEAN -> { if (!(c.value() instanceof Boolean)) throw ApiException.badRequest(c.field() + " must be compared with true or false."); }
                case TEXT -> {
                    if (!(c.value() instanceof String s) || s.isBlank() || s.length() > 100)
                        throw ApiException.badRequest(c.field() + " must be compared with text of 1 to 100 characters.");
                }
            }
        }
        if (actionType == null || !ACTIONS.contains(actionType)) throw ApiException.badRequest("The action must be CREATE_TASK, NOTIFY or BRIEFING.");
        switch (actionType) {
            case "BRIEFING" -> {
                if (!"SCHEDULE".equals(triggerType)) throw ApiException.badRequest("A briefing runs at a daily time, not on an event.");
                if (!params.isEmpty()) throw ApiException.badRequest("A briefing takes no settings.");
            }
            case "CREATE_TASK" -> {
                checkTemplate(params.get("title"), 200, "Task title", fields, true);
                Object off = params.get("dueOffsetDays");
                if (off != null && !(off instanceof Integer i && i >= -60 && i <= 60))
                    throw ApiException.badRequest("Days before or after must be a whole number between -60 and 60.");
                Object p = params.get("priority");
                if (p != null && !(p instanceof Integer i && i >= 1 && i <= 4)) throw ApiException.badRequest("Priority must be 1 to 4.");
                Set<String> allowed = Set.of("title", "dueOffsetDays", "priority");
                for (String k : params.keySet()) if (!allowed.contains(k)) throw ApiException.badRequest("Unknown task setting \"" + k + "\".");
            }
            default -> { // NOTIFY
                checkTemplate(params.get("title"), 200, "Notification title", fields, true);
                checkTemplate(params.get("body"), 1000, "Notification text", fields, false);
                for (String k : params.keySet()) if (!Set.of("title", "body").contains(k)) throw ApiException.badRequest("Unknown notification setting \"" + k + "\".");
            }
        }
    }

    private static void checkTemplate(Object v, int max, String label, Map<String, FieldType> fields, boolean required) {
        if (v == null && !required) return;
        if (!(v instanceof String s) || s.isBlank()) throw ApiException.badRequest(label + " is required.");
        if (s.length() > max) throw ApiException.badRequest(label + " can be at most " + max + " characters.");
        Matcher m = PLACEHOLDER.matcher(s);
        while (m.find()) {
            if (!fields.containsKey(m.group(1)))
                throw ApiException.badRequest("{" + m.group(1) + "} isn't available here. You can use: " + String.join(", ", fields.keySet().stream().map(k -> "{" + k + "}").toList()) + ".");
        }
    }

    /** True when every condition holds for these facts. A missing fact fails its condition. */
    public static boolean matches(List<Condition> conditions, Map<String, Object> facts) {
        for (Condition c : conditions) {
            Object actual = facts.get(c.field());
            if (actual == null) return false;
            boolean ok = switch (c.op()) {
                case "contains" -> actual.toString().toLowerCase(Locale.ROOT).contains(c.value().toString().toLowerCase(Locale.ROOT));
                case "gte" -> actual instanceof Number n && n.doubleValue() >= ((Number) c.value()).doubleValue();
                case "lte" -> actual instanceof Number n && n.doubleValue() <= ((Number) c.value()).doubleValue();
                default -> actual instanceof Number n && c.value() instanceof Number v ? n.doubleValue() == v.doubleValue()
                        : actual.toString().equalsIgnoreCase(c.value().toString());
            };
            if (!ok) return false;
        }
        return true;
    }

    /** Fills {placeholders} from the facts; the result is plain text, shown as text (never as HTML). */
    public static String render(String template, Map<String, Object> facts) {
        if (template == null) return null;
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            Object v = facts.get(m.group(1));
            String text = v == null ? "" : v instanceof Number n && "amount".equals(m.group(1)) ? rupees(n.doubleValue()) : v.toString();
            m.appendReplacement(out, Matcher.quoteReplacement(text));
        }
        m.appendTail(out);
        return out.toString().replaceAll("\\s+", " ").strip();
    }

    /** ₹1,23,456.50 style (Indian grouping), dropping .00. */
    static String rupees(double amount) {
        long paise = Math.round(amount * 100);
        long whole = paise / 100;
        int frac = (int) Math.abs(paise % 100);
        String digits = Long.toString(Math.abs(whole));
        StringBuilder g = new StringBuilder();
        if (digits.length() > 3) {
            String head = digits.substring(0, digits.length() - 3);
            for (int i = 0; i < head.length(); i++) {
                if (i > 0 && (head.length() - i) % 2 == 0) g.append(',');
                g.append(head.charAt(i));
            }
            g.append(',').append(digits.substring(digits.length() - 3));
        } else g.append(digits);
        return (whole < 0 ? "-" : "") + "₹" + g + (frac == 0 ? "" : "." + (frac < 10 ? "0" : "") + frac);
    }

    public static List<Condition> parseConditions(List<Map<String, Object>> raw) {
        List<Condition> out = new ArrayList<>();
        if (raw == null) return out;
        for (Map<String, Object> m : raw) {
            if (m == null) throw ApiException.badRequest("Each condition needs a field, an operator and a value.");
            Object f = m.get("field");
            Object op = m.get("op");
            if (!(f instanceof String) || !(op instanceof String)) throw ApiException.badRequest("Each condition needs a field, an operator and a value.");
            Object v = m.get("value");
            out.add(new Condition((String) f, (String) op, v));
        }
        return out;
    }

    private static Map<String, FieldType> fields(Object... kv) {
        Map<String, FieldType> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], (FieldType) kv[i + 1]);
        return java.util.Collections.unmodifiableMap(m);
    }
}
