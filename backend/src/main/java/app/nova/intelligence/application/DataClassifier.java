package app.nova.intelligence.application;

import app.nova.intelligence.domain.DataClass;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Decides whether a chat message may go to a cloud provider. Deterministic and deliberately cautious: anything that
 * looks like it refers to the user's own data, people in their life, or contains identifiers is PERSONAL.
 * A wrong PERSONAL only means a slower local answer; a wrong GENERAL would leak data, so ties go to PERSONAL.
 */
public final class DataClassifier {

    private DataClassifier() {}

    public record Verdict(DataClass dataClass, String reason) {}

    private static final List<Pattern> IDENTIFIERS = List.of(
            Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+"),                                   // email
            Pattern.compile("(?<!\\d)(?:\\+?91[\\s-]?)?[6-9]\\d{4}[\\s-]?\\d{5}(?!\\d)"),       // Indian mobile
            Pattern.compile("(?i)\\b[A-Z]{5}\\d{4}[A-Z]\\b"),                                    // PAN
            Pattern.compile("(?<!\\d)\\d{4}[\\s-]?\\d{4}[\\s-]?\\d{4}(?!\\d)"),                  // Aadhaar / card groups
            Pattern.compile("(?<!\\d)\\d{9,18}(?!\\d)"),                                         // account / card numbers
            Pattern.compile("(?i)\\b[A-Z]{4}0[A-Z0-9]{6}\\b"),                                    // IFSC
            Pattern.compile("(?i)(₹|\\brs\\.?\\s?\\d|\\binr\\s?\\d|\\d\\s?(lakh|lakhs|crore|crores)\\b)") // money amounts
    );

    /** First-person references to the user's own data or life. */
    private static final Pattern PERSONAL_TOPIC = Pattern.compile("(?i)\\b(my|mine|our|i|i'm|i've|i'd|me)\\b.{0,40}\\b("
            + "document|documents|file|files|pdf|upload|uploaded|bill|bills|invoice|invoices|receipt|receipts|statement|statements|"
            + "bank|account|accounts|card|loan|emi|salary|income|spend|spent|spending|expense|expenses|budget|budgets|transaction|transactions|"
            + "lease|agreement|contract|warranty|policy|flat|house|car|vehicle|subscription|subscriptions|payment|payments|paid|pay|tax|taxes|itr|gst|rent|investment|investments|savings|money|finance|finances|"
            + "task|tasks|todo|todos|calendar|schedule|meeting|meetings|appointment|appointments|event|events|deadline|deadlines|"
            + "memory|memories|note|notes|password|address|phone|email|"
            + "health|medical|doctor|medicine|medicines|prescription|diagnosis|report|reports|insurance|"
            + "family|wife|husband|partner|son|daughter|mother|father|mom|dad|amma|appa|brother|sister|friend|boss|manager|colleague)\\b");

    private static final Pattern ABOUT_ME = Pattern.compile("(?i)(\\bremember\\b|what do you know about me|\\babout me\\b|\\bmy name\\b|\\bwho am i\\b)");

    public static Verdict classify(String message) {
        if (message == null) return new Verdict(DataClass.PERSONAL, "empty");
        for (Pattern p : IDENTIFIERS) if (p.matcher(message).find()) return new Verdict(DataClass.PERSONAL, "contains an identifier or amount");
        if (ABOUT_ME.matcher(message).find()) return new Verdict(DataClass.PERSONAL, "about you");
        if (PERSONAL_TOPIC.matcher(message).find()) return new Verdict(DataClass.PERSONAL, "refers to your own data");
        return new Verdict(DataClass.GENERAL, "general question");
    }
}
