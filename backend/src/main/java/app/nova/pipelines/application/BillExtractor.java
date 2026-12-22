package app.nova.pipelines.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pulls bill fields out of a document's text with plain rules (no AI, so it is fast, private and repeatable), then
 * checks them. Built for Indian bills: amounts in ₹/Rs./INR with lakh-style commas, dates written day first.
 * Anything it can't find or that fails a check is reported, never guessed silently.
 */
public final class BillExtractor {

    /** Upper bound for a single household bill: ₹1 crore, in paise. Larger amounts are almost certainly misreads. */
    static final long MAX_AMOUNT_MINOR = 1_000_000_000L;
    private static final int MAX_SCAN_CHARS = 20_000;

    public record Fields(String provider, boolean providerGuessed, Long amountMinor, String currency, boolean currencyAssumed,
                         LocalDate dueOn, String accountRef, String billingPeriod) {}

    public record Issue(String code, String message) {}

    public record Result(Fields fields, List<Issue> issues) {
        public boolean valid() {
            return issues.isEmpty();
        }
    }

    private static final String MONTHS = "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?";
    private static final Map<String, Integer> MONTH_NUM = Map.ofEntries(Map.entry("jan", 1), Map.entry("feb", 2), Map.entry("mar", 3),
            Map.entry("apr", 4), Map.entry("may", 5), Map.entry("jun", 6), Map.entry("jul", 7), Map.entry("aug", 8), Map.entry("sep", 9),
            Map.entry("oct", 10), Map.entry("nov", 11), Map.entry("dec", 12));

    // Most specific labels first: "Total amount due" must win over a bare "Amount" elsewhere on the page.
    private static final List<String> AMOUNT_LABELS = List.of(
            "total\\s+amount\\s+due", "net\\s+amount\\s+payable", "amount\\s+payable", "total\\s+payable", "net\\s+payable",
            "amount\\s+due", "total\\s+due", "bill\\s+amount", "grand\\s+total", "total\\s+amount", "amount");
    // Possessive quantifiers (*+, ?+) so a label followed by lots of spaces and no number fails fast instead of backtracking.
    private static final String MONEY = "\\s{0,3}+(?:\\(\\s{0,3}+(?:rs\\.?|inr|₹)\\s{0,3}+\\))?+\\s{0,3}+(?:in\\s{1,3}+(?:rs\\.?|inr|₹)\\s{0,3}+)?+[:\\-–=]?+\\s{0,3}+"
            + "(rs\\.?+|inr|₹|usd|us\\$|\\$|eur|€|gbp|£)?+\\s{0,3}+([0-9]{1,3}(?:,[0-9]{2,3})+(?:\\.[0-9]{1,2})?|[0-9]+(?:\\.[0-9]{1,2})?)(?![0-9])";

    private static final Pattern DUE_LABEL = Pattern.compile(
            "(?i)(?:payment\\s+due\\s+date|due\\s+date|payment\\s+due|pay\\s+by|pay\\s+before|due\\s+on|last\\s+date(?:\\s+(?:for|of)\\s+payment)?)\\s*[:\\-–]?\\s*");
    private static final Pattern DATE_DMY = Pattern.compile("^(\\d{1,2})[/\\-.](\\d{1,2})[/\\-.](\\d{4}|\\d{2})(?!\\d)");
    private static final Pattern DATE_ISO = Pattern.compile("^(\\d{4})-(\\d{1,2})-(\\d{1,2})(?!\\d)");
    private static final Pattern DATE_D_MON_Y = Pattern.compile("(?i)^(\\d{1,2})(?:st|nd|rd|th)?[\\s\\-]+(" + MONTHS + ")\\.?[\\s\\-,]+(\\d{4})");
    private static final Pattern DATE_MON_D_Y = Pattern.compile("(?i)^(" + MONTHS + ")\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?,?\\s+(\\d{4})");

    private static final Pattern ACCOUNT = Pattern.compile(
            "(?i)\\b(?:consumer\\s+(?:no|number)|account\\s+(?:no|number)|a/c\\s+no|customer\\s+(?:id|no|number)|ca\\s+no|service\\s+(?:no|number)"
                    + "|connection\\s+(?:no|number)|subscriber\\s+id|policy\\s+(?:no|number))\\b(?:\\.\\s*+[:\\-#–]?+|\\s*+[:\\-#–])\\s*+([A-Za-z0-9][A-Za-z0-9\\-/]{3,29}(?: [0-9]{2,10}){0,3})(?![A-Za-z0-9])");
    private static final Pattern PERIOD = Pattern.compile(
            "(?im)(?:billing\\s+period|bill\\s+period|billing\\s+month|bill\\s+month|statement\\s+period|for\\s+the\\s+month\\s+of)\\s*[:\\-–]?\\s*([^\\n]{3,60})");
    private static final Pattern PROVIDER_LABEL = Pattern.compile(
            "(?im)^\\s*(?:biller|provider|service\\s+provider|company|billed\\s+by|from)\\s*[:\\-–]\\s*([^\\n]{2,80})$");
    // A month followed by a four-digit year, or an apostrophe year ('26). "Dec 15" is a day, not a year.
    private static final Pattern MONTH_YEAR = Pattern.compile("(?i)\\b(" + MONTHS + ")\\.?[ \\-,]{0,3}+(\\d{4}|'\\d{2})\\b");
    private static final Pattern SENTENCE_START = Pattern.compile("(?i)^(thank|dear|hello|hi|please|welcome|your|this|we)\\b");
    private static final Pattern GENERIC_HEADING = Pattern.compile(
            "(?i)^(tax\\s+)?(invoice|bill|receipt|statement|e-?bill|electricity\\s+bill|bill\\s+of\\s+supply|original|duplicate|page\\s+\\d+.*)$");

    private BillExtractor() {}

    /** @param text the document's extracted text, or null when it has none (scanned) */
    public static Result extract(String text, LocalDate today) {
        if (text == null || text.isBlank()) {
            return new Result(new Fields(null, false, null, null, false, null, null, null),
                    List.of(new Issue("NO_TEXT", "No readable text: the file looks scanned. Enter the bill details yourself.")));
        }
        // PDF text often pads columns with long runs of spaces; one space is enough for every rule below.
        String t = (text.length() > MAX_SCAN_CHARS ? text.substring(0, MAX_SCAN_CHARS) : text).replaceAll("[\\h]+", " ");

        Long amount = null;
        String currency = null;
        boolean currencyAssumed = false;
        for (String label : AMOUNT_LABELS) {
            Matcher m = Pattern.compile("(?i)\\b" + label + "\\b" + MONEY).matcher(t);
            if (m.find()) {
                amount = toMinor(m.group(2));
                currency = currencyOf(m.group(1));
                break;
            }
        }
        if (amount != null && currency == null) {
            if (Pattern.compile("(?i)(₹|\\brs\\.?\\s*[0-9]|\\binr\\b|rupees)").matcher(t).find()) currency = "INR";
            else if (Pattern.compile("(\\$|\\busd\\b)").matcher(t).find()) currency = "USD";
            else {
                currency = "INR";
                currencyAssumed = true;
            }
        }

        LocalDate due = null;
        Matcher dm = DUE_LABEL.matcher(t);
        while (due == null && dm.find()) {
            due = parseDate(t.substring(dm.end(), Math.min(t.length(), dm.end() + 40)));
        }

        String account = null;
        Matcher am = ACCOUNT.matcher(t);
        if (am.find()) account = am.group(1).replace(" ", "").toUpperCase(Locale.ROOT);

        String period = null;
        Matcher pm = PERIOD.matcher(t);
        if (pm.find()) period = normalisePeriod(pm.group(1).strip());

        String provider = null;
        boolean guessed = false;
        Matcher prov = PROVIDER_LABEL.matcher(t);
        if (prov.find()) provider = clean(prov.group(1));
        if (provider == null) {
            provider = firstHeading(t);
            guessed = provider != null;
        }

        Fields f = new Fields(provider, guessed, amount, currency, currencyAssumed, due, account, period);
        return new Result(f, validate(f, today));
    }

    /** The checks a bill must pass before NOVA records it. Also used when the user corrects a quarantined bill. */
    public static List<Issue> validate(Fields f, LocalDate today) {
        List<Issue> issues = new ArrayList<>();
        if (f.provider() == null || f.provider().isBlank()) issues.add(new Issue("MISSING_PROVIDER", "Couldn't tell who the bill is from."));
        else if (f.provider().length() > 100) issues.add(new Issue("INVALID_PROVIDER", "The provider name is longer than 100 characters."));
        if (f.amountMinor() == null) issues.add(new Issue("MISSING_AMOUNT", "Couldn't find the amount due."));
        else if (f.amountMinor() <= 0) issues.add(new Issue("INVALID_AMOUNT", "The amount due must be more than zero."));
        else if (f.amountMinor() > MAX_AMOUNT_MINOR) issues.add(new Issue("INVALID_AMOUNT", "The amount is over ₹1 crore, which is probably a misread."));
        if (f.currency() != null && !"INR".equals(f.currency()))
            issues.add(new Issue("UNSUPPORTED_CURRENCY", "The bill is in " + f.currency() + "; NOVA records bills in rupees only."));
        if (f.dueOn() == null) issues.add(new Issue("MISSING_DUE_DATE", "Couldn't find the due date."));
        else if (f.dueOn().isBefore(today.minusDays(365)) || f.dueOn().isAfter(today.plusDays(365)))
            issues.add(new Issue("IMPLAUSIBLE_DUE_DATE", "The due date is more than a year away from today, which is probably a misread."));
        return issues;
    }

    static Long toMinor(String number) {
        try {
            BigDecimal v = new BigDecimal(number.replace(",", ""));
            return v.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            return null;
        }
    }

    private static String currencyOf(String token) {
        if (token == null) return null;
        String s = token.toLowerCase(Locale.ROOT);
        if (s.startsWith("rs") || s.equals("inr") || s.equals("₹")) return "INR";
        if (s.contains("$") || s.equals("usd")) return "USD";
        if (s.equals("eur") || s.equals("€")) return "EUR";
        return "GBP";
    }

    /** Parses a date at the start of {@code s}. Numeric dates are read day first, as Indian bills write them. */
    static LocalDate parseDate(String s) {
        String in = s.strip();
        try {
            Matcher m = DATE_ISO.matcher(in);
            if (m.find()) return LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
            m = DATE_DMY.matcher(in);
            if (m.find()) return LocalDate.of(year(m.group(3)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)));
            m = DATE_D_MON_Y.matcher(in);
            if (m.find()) return LocalDate.of(Integer.parseInt(m.group(3)), month(m.group(2)), Integer.parseInt(m.group(1)));
            m = DATE_MON_D_Y.matcher(in);
            if (m.find()) return LocalDate.of(Integer.parseInt(m.group(3)), month(m.group(1)), Integer.parseInt(m.group(2)));
        } catch (DateTimeException | NumberFormatException e) {
            return null;
        }
        return null;
    }

    /** "01/11/2026 to 30/11/2026" or "November 2026" becomes "2026-11"; anything else is kept as written (trimmed). */
    public static String normalisePeriod(String raw) {
        String s = raw.length() > 60 ? raw.substring(0, 60) : raw;
        LocalDate last = null;
        for (String part : s.split("(?i)\\s+(?:to|till|until)\\s+|\\s+[-–]\\s+")) {
            LocalDate d = parseDate(part);
            if (d != null) last = d;
        }
        if (last != null) return YearMonth.from(last).toString();
        Matcher my = MONTH_YEAR.matcher(s);
        while (my.find()) {
            try {
                return YearMonth.of(year(my.group(2).replace("'", "")), month(my.group(1))).toString();
            } catch (DateTimeException e) {
                // keep looking
            }
        }
        String c = clean(s);
        return c == null ? null : c.length() > 40 ? c.substring(0, 40) : c;
    }

    private static String firstHeading(String t) {
        int seen = 0;
        for (String line : t.split("\\R")) {
            String l = clean(line);
            if (l == null) continue;
            if (++seen > 5) break;
            long letters = l.chars().filter(Character::isLetter).count();
            long digits = l.chars().filter(Character::isDigit).count();
            if (letters >= 3 && digits <= 2 && l.length() <= 80 && l.split(" ").length <= 6 && !l.contains(":")
                    && !GENERIC_HEADING.matcher(l).matches() && !SENTENCE_START.matcher(l).find()) return l;
        }
        return null;
    }

    private static String clean(String s) {
        if (s == null) return null;
        String c = s.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").strip();
        return c.isEmpty() ? null : c;
    }

    private static int year(String y) {
        int v = Integer.parseInt(y);
        return y.length() == 2 ? 2000 + v : v;
    }

    private static int month(String name) {
        return MONTH_NUM.get(name.substring(0, 3).toLowerCase(Locale.ROOT));
    }
}
