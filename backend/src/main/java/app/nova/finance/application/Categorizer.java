package app.nova.finance.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Rule-based category suggestion for imported transactions (deterministic, explainable, no data leaves the server).
 * Phase 7 adds a learned classifier on top; these rules remain the fallback.
 */
@Component
public class Categorizer {

    public static final List<String> CATEGORIES = List.of(
            "Groceries", "Dining", "Transport", "Utilities", "Rent", "Shopping", "Entertainment",
            "Health", "Education", "Subscriptions", "Travel", "Insurance", "Investments", "Salary", "Income", "Transfers", "Other");

    private static final Map<String, List<String>> RULES = new LinkedHashMap<>();
    static {
        RULES.put("Salary", List.of("salary", "payroll", "sal cr"));
        RULES.put("Rent", List.of("rent", "landlord"));
        RULES.put("Utilities", List.of("electricity", "tneb", "bescom", "water bill", "gas bill", "broadband", "airtel", "jio", "vodafone", "bsnl", "recharge", "postpaid"));
        RULES.put("Subscriptions", List.of("netflix", "spotify", "prime", "hotstar", "youtube premium", "icloud", "google one", "subscription"));
        RULES.put("Groceries", List.of("bigbasket", "blinkit", "zepto", "dmart", "grocery", "supermarket", "instamart", "more retail"));
        RULES.put("Dining", List.of("swiggy", "zomato", "restaurant", "cafe", "coffee", "starbucks", "dominos", "mcdonald"));
        RULES.put("Transport", List.of("uber", "ola", "rapido", "metro", "fuel", "petrol", "irctc", "fastag", "parking"));
        RULES.put("Travel", List.of("makemytrip", "goibibo", "indigo", "air india", "vistara", "hotel", "airbnb", "cleartrip"));
        RULES.put("Shopping", List.of("amazon", "flipkart", "myntra", "ajio", "nykaa", "meesho"));
        RULES.put("Entertainment", List.of("bookmyshow", "pvr", "inox", "steam", "playstation"));
        RULES.put("Health", List.of("pharmacy", "apollo", "medplus", "hospital", "clinic", "1mg", "pharmeasy", "practo"));
        RULES.put("Education", List.of("udemy", "coursera", "school fee", "college", "tuition", "books"));
        RULES.put("Insurance", List.of("insurance", "lic ", "policy premium"));
        RULES.put("Investments", List.of("mutual fund", "sip", "zerodha", "groww", "nps", "ppf"));
        RULES.put("Transfers", List.of("upi transfer", "neft", "imps", "self transfer"));
    }

    private static final Map<String, java.util.regex.Pattern> PATTERNS = new LinkedHashMap<>();
    static {
        RULES.forEach((cat, kws) -> PATTERNS.put(cat, java.util.regex.Pattern.compile(
                "\\b(?:" + String.join("|", kws.stream().map(k -> java.util.regex.Pattern.quote(k.trim())).toList()) + ")\\b")));
    }

    /** First matching category by whole-word keyword ("rent" does not match "current"). */
    public String suggest(String description) {
        String d = description.toLowerCase(Locale.ROOT);
        for (var e : PATTERNS.entrySet()) {
            if (e.getValue().matcher(d).find()) return e.getKey();
        }
        return "Other";
    }
}
