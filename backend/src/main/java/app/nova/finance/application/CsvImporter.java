package app.nova.finance.application;

import app.nova.shared.error.ApiException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * Parses bank-statement style CSV files. Recognises a header row with date / description / amount columns,
 * or separate debit / credit columns (common in Indian bank exports). Row errors are reported, not fatal.
 */
@Component
public class CsvImporter {

    public static final int MAX_ROWS = 5000;

    public record Row(int line, LocalDate date, String description, long signedAmountMinor) {}

    public record Result(List<Row> rows, List<String> errors) {}

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy"),
            DateTimeFormatter.ofPattern("dd/MM/yy"),
            DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("d/M/yyyy"));

    public Result parse(InputStream in) {
        List<Row> rows = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String headerLine = r.readLine();
            if (headerLine == null) throw ApiException.badRequest("The file is empty.");
            List<String> header = split(headerLine.replace("\uFEFF", "")).stream().map(h -> h.trim().toLowerCase(Locale.ROOT)).toList();
            int date = find(header, "date", "txn date", "transaction date", "value date");
            int desc = find(header, "description", "narration", "details", "particulars", "remarks");
            int amount = find(header, "amount", "amt");
            int debit = find(header, "debit", "withdrawal", "withdrawal amt", "dr");
            int credit = find(header, "credit", "deposit", "deposit amt", "cr");
            if (date < 0 || desc < 0 || (amount < 0 && debit < 0 && credit < 0)) {
                throw ApiException.badRequest("Couldn't find date, description and amount (or debit/credit) columns in the header.");
            }
            String line;
            int lineNo = 1;
            while ((line = r.readLine()) != null) {
                lineNo++;
                if (line.isBlank()) continue;
                if (rows.size() >= MAX_ROWS) {
                    errors.add("Stopped after " + MAX_ROWS + " rows.");
                    break;
                }
                List<String> cells = split(line);
                try {
                    LocalDate d = parseDate(cell(cells, date));
                    String description = cell(cells, desc).trim();
                    if (description.isEmpty()) throw new IllegalArgumentException("missing description");
                    long signed;
                    if (amount >= 0 && !cell(cells, amount).isBlank()) {
                        signed = Money.parseMinor(cell(cells, amount));
                    } else {
                        String dr = debit >= 0 ? cell(cells, debit) : "";
                        String cr = credit >= 0 ? cell(cells, credit) : "";
                        if (!dr.isBlank() && Money.parseMinor(dr) != 0) signed = -Math.abs(Money.parseMinor(dr));
                        else if (!cr.isBlank()) signed = Math.abs(Money.parseMinor(cr));
                        else throw new IllegalArgumentException("missing amount");
                    }
                    if (signed == 0) throw new IllegalArgumentException("zero amount");
                    rows.add(new Row(lineNo, d, description.length() > 200 ? description.substring(0, 200) : description, signed));
                } catch (RuntimeException e) {
                    errors.add("Line " + lineNo + ": " + (e instanceof ApiException ae ? ae.getMessage() : e.getMessage()));
                }
            }
        } catch (IOException e) {
            throw ApiException.badRequest("Couldn't read the file.");
        }
        return new Result(rows, errors);
    }

    private static LocalDate parseDate(String s) {
        String v = s.trim();
        for (DateTimeFormatter f : DATE_FORMATS) {
            try {
                return LocalDate.parse(v, f);
            } catch (DateTimeParseException ignored) {
                // try next format
            }
        }
        throw new IllegalArgumentException("unrecognised date \"" + v + "\"");
    }

    private static int find(List<String> header, String... names) {
        for (String n : names) {
            int i = header.indexOf(n);
            if (i >= 0) return i;
        }
        return -1;
    }

    private static String cell(List<String> cells, int i) {
        return i < cells.size() ? cells.get(i) : "";
    }

    /** RFC 4180 field splitting (quoted fields, doubled quotes). */
    static List<String> split(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') { cur.append('"'); i++; }
                else if (c == '"') quoted = false;
                else cur.append(c);
            } else if (c == '"') quoted = true;
            else if (c == ',') { out.add(cur.toString()); cur.setLength(0); }
            else cur.append(c);
        }
        out.add(cur.toString());
        return out;
    }
}
