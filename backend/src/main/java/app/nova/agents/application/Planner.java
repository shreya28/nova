package app.nova.agents.application;

import app.nova.intelligence.application.LocalModel;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Turns a request into a list of tool calls with one call to the on-device model. The planner sees only the
 * request, the tool list and resolved dates: never document text, memories or other results, so instructions hidden
 * in a document can't make an agent propose anything.
 */
@Component
public class Planner {

    public static final int MAX_STEPS = 6;

    public record PlannedStep(String tool, JsonNode args, String why) {}

    public static class PlanException extends RuntimeException {
        public PlanException(String message) { super(message); }
    }

    private final LocalModel model;
    private final JsonMapper json;

    public Planner(LocalModel model, JsonMapper json) {
        this.model = model;
        this.json = json;
    }

    static Map<String, Object> schema(Set<String> allowedTools) {
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("type", "object");
        step.put("properties", Map.of(
                "tool", Map.of("type", "string", "enum", withNone(allowedTools)),
                "args", Map.of("type", "object"),
                "why", Map.of("type", "string")));
        step.put("required", List.of("tool", "args", "why"));
        return Map.of("type", "object",
                // At least one step: measured on granite4.1:3b, an allowed empty list became a shortcut for clear requests
                // ("Which tasks are open?" → no steps). "none" is the explicit, reasoned way to say nothing fits.
                "properties", Map.of("steps", Map.of("type", "array", "minItems", 1, "maxItems", MAX_STEPS, "items", step)),
                "required", List.of("steps"));
    }

    /**
     * Instructions that stay identical between runs (no clock, no user data), so the local model can reuse its
     * cached work on them instead of re-reading several hundred tokens on a slow CPU every time.
     */
    public static String systemPrompt(List<Tools.Spec> tools) {
        StringBuilder sb = new StringBuilder("""
                You plan actions for NOVA, a personal assistant. Output ONLY JSON matching the schema: the tool calls that \
                answer the user's request.
                Dates look like 2026-12-22; date-times like 2026-12-22T15:00. The current date and time are given with the request.
                """);
        sb.append("Tools:\n");
        for (Tools.Spec t : tools) {
            sb.append("- ").append(t.name()).append(' ').append(t.signature()).append("  ").append(t.description())
                    .append(t.permission() == app.nova.agents.domain.AgentTypes.Permission.WRITE ? " (the user reviews it first)" : "").append('\n');
        }
        sb.append("""
                Rules:
                - Copy dates from RESOLVED DATES exactly; never calculate dates yourself.
                - If the user asks to add, create, schedule or book something, call the matching create tool directly with \
                the details they gave. The user reviews every change before it happens.
                - Only fill in fields the user stated. Never invent places, times or ids.
                - Use as few steps as possible.
                - If no tool can help with the request, return one step with tool "none" and explain why.
                """);
        return sb.toString();
    }

    public List<PlannedStep> plan(String goal, List<Tools.Spec> tools, ZonedDateTime now) {
        if (tools.isEmpty()) return List.of();
        String user = userPrompt(goal, now);
        Set<String> names = new java.util.LinkedHashSet<>();
        tools.forEach(t -> names.add(t.name()));
        String raw = model.structured(systemPrompt(tools), user, schema(names), 700);
        return parse(raw, names);
    }

    public static String userPrompt(String goal, ZonedDateTime now) {
        List<String> hints = DateHints.resolve(goal, now);
        return "NOW: " + DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ENGLISH).format(now) + ", timezone " + now.getZone().getId()
                + "\n\nREQUEST: " + goal
                + "\n\nRESOLVED DATES:\n" + (hints.isEmpty() ? "(none mentioned)" : String.join("\n", hints));
    }

    List<PlannedStep> parse(String raw, Set<String> allowed) {
        JsonNode root;
        try {
            root = json.readTree(raw);
        } catch (RuntimeException e) {
            throw new PlanException("The on-device model returned a plan that couldn't be read. Try rephrasing your request.");
        }
        JsonNode steps = root.path("steps");
        if (!steps.isArray()) throw new PlanException("The on-device model returned a plan that couldn't be read. Try rephrasing your request.");
        List<PlannedStep> out = new ArrayList<>();
        for (JsonNode s : steps) {
            if (out.size() == MAX_STEPS) break;
            String tool = s.path("tool").asString("");
            if (tool.equals(NONE)) continue; // the model's way of saying nothing fits
            // Unknown tools are kept so the audit trail shows what the model tried; they are refused, never run.
            out.add(new PlannedStep(tool, s.path("args").isObject() ? s.path("args") : json.createObjectNode(), truncate(s.path("why").asString(""), 300)));
        }
        return out;
    }

    static final String NONE = "none";

    private static List<String> withNone(Set<String> tools) {
        List<String> out = new ArrayList<>(tools);
        out.add(NONE);
        return out;
    }

    private static String truncate(String s, int max) {
        String t = s.replaceAll("\\s+", " ").strip();
        return t.length() <= max ? t : t.substring(0, max - 1) + "…";
    }
}
