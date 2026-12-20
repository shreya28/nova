package app.nova.finance.application;

import app.nova.shared.error.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Parses user-facing amounts ("1,23,456.50", "₹499", "Rs. 1,200") into minor units without floating point. */
public final class Money {

    private Money() {}

    public static long parseMinor(String raw) {
        if (raw == null) throw ApiException.badRequest("Amount is required.");
        String s = raw.trim().replaceAll("(?i)^(inr|rs\\.?|₹)\\s*", "").replace(",", "").replace(" ", "");
        boolean negative = s.startsWith("-") || (s.startsWith("(") && s.endsWith(")"));
        s = s.replaceAll("[()\\-+]", "");
        try {
            BigDecimal v = new BigDecimal(s);
            if (v.scale() > 2) v = v.setScale(2, RoundingMode.HALF_UP);
            long minor = v.movePointRight(2).longValueExact();
            return negative ? -minor : minor;
        } catch (NumberFormatException | ArithmeticException e) {
            throw ApiException.badRequest("Couldn't read the amount \"" + raw + "\".");
        }
    }
}
