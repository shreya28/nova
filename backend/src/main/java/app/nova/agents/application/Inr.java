package app.nova.agents.application;

/** Formats paise as rupees with Indian digit grouping: 12345678 → ₹1,23,456.78; whole rupees drop ".00". */
public final class Inr {

    private Inr() {}

    public static String format(long minor) {
        boolean negative = minor < 0;
        long abs = Math.abs(minor);
        long rupees = abs / 100;
        long paise = abs % 100;
        String digits = Long.toString(rupees);
        StringBuilder grouped = new StringBuilder();
        if (digits.length() <= 3) {
            grouped.append(digits);
        } else {
            String head = digits.substring(0, digits.length() - 3);
            String tail = digits.substring(digits.length() - 3);
            StringBuilder h = new StringBuilder();
            for (int i = head.length(); i > 0; i -= 2) {
                h.insert(0, head.substring(Math.max(0, i - 2), i));
                if (i - 2 > 0) h.insert(0, ',');
            }
            grouped.append(h).append(',').append(tail);
        }
        return (negative ? "-" : "") + "₹" + grouped + (paise == 0 ? "" : String.format(".%02d", paise));
    }
}
