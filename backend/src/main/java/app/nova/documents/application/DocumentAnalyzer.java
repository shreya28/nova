package app.nova.documents.application;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

/**
 * Detects file type from magic bytes (never trusting the client's Content-Type), extracts text, and classifies
 * the document with transparent keyword rules. Images are stored but marked NEEDS_OCR: OCR runs locally in Phase 8.
 */
@Component
public class DocumentAnalyzer {

    public static final int MAX_TEXT_CHARS = 200_000;
    static final int MAX_PDF_PAGES = 50;

    public enum Kind {
        PDF("application/pdf"), PNG("image/png"), JPEG("image/jpeg"), TEXT("text/plain"), CSV("text/csv");

        public final String mime;

        Kind(String mime) { this.mime = mime; }
    }

    public record Classification(String type, float confidence) {}

    private static final Map<String, List<String>> TYPE_RULES = new LinkedHashMap<>();
    static {
        TYPE_RULES.put("BILL", List.of("amount due", "due date", "bill date", "billing period", "consumer no", "consumer number",
                "account number", "electricity", "units consumed", "total payable", "pay by"));
        TYPE_RULES.put("INVOICE", List.of("invoice", "gstin", "tax invoice", "hsn", "invoice no", "cgst", "sgst", "igst"));
        TYPE_RULES.put("RECEIPT", List.of("receipt", "paid", "payment received", "thank you for your payment", "transaction id"));
        TYPE_RULES.put("BANK_STATEMENT", List.of("statement of account", "opening balance", "closing balance", "withdrawal", "deposit", "ifsc"));
        TYPE_RULES.put("CONTRACT", List.of("agreement", "hereinafter", "terms and conditions", "party", "witness", "effective date"));
        TYPE_RULES.put("MEDICAL", List.of("prescription", "patient", "diagnosis", "dosage", "hospital", "doctor"));
    }

    public Kind detect(byte[] b, String filename) {
        if (b.length >= 5 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F' && b[4] == '-') return Kind.PDF;
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return Kind.PNG;
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return Kind.JPEG;
        if (looksLikeText(b)) {
            return filename != null && filename.toLowerCase(Locale.ROOT).endsWith(".csv") ? Kind.CSV : Kind.TEXT;
        }
        return null;
    }

    /** Extracts text; returns null when the file has no extractable text (scanned PDF, image). */
    public String extractText(Kind kind, byte[] content) throws IOException {
        String text = switch (kind) {
            case PDF -> {
                try (PDDocument pdf = Loader.loadPDF(content)) {
                    if (pdf.isEncrypted()) throw new IOException("encrypted");
                    PDFTextStripper stripper = new PDFTextStripper();
                    stripper.setEndPage(Math.min(pdf.getNumberOfPages(), MAX_PDF_PAGES));
                    yield stripper.getText(pdf);
                }
            }
            case TEXT, CSV -> new String(content, StandardCharsets.UTF_8);
            case PNG, JPEG -> null;
        };
        if (text == null) return null;
        text = text.replace('\u0000', ' ').replaceAll("[ \\t\\x0B\\f\\r]+", " ").replaceAll("\\n{3,}", "\n\n").strip();
        if (text.isEmpty()) return null;
        return text.length() > MAX_TEXT_CHARS ? text.substring(0, MAX_TEXT_CHARS) : text;
    }

    public Classification classify(String filename, String text) {
        String hay = ((filename == null ? "" : filename) + "\n" + (text == null ? "" : text)).toLowerCase(Locale.ROOT);
        String best = "OTHER";
        int bestHits = 0;
        for (var e : TYPE_RULES.entrySet()) {
            int hits = 0;
            for (String kw : e.getValue()) if (hay.contains(kw)) hits++;
            if (hits > bestHits) {
                bestHits = hits;
                best = e.getKey();
            }
        }
        if (bestHits == 0) return new Classification("OTHER", 0.0f);
        // Saturating confidence: 1 hit = 0.4, 2 = 0.6, 3 = 0.75, 4+ ≈ 0.85+
        float confidence = (float) Math.min(0.95, 1 - Math.pow(0.6, bestHits));
        return new Classification(best, Math.round(confidence * 100) / 100f);
    }

    private static boolean looksLikeText(byte[] b) {
        int n = Math.min(b.length, 4096);
        if (n == 0) return false;
        int control = 0;
        for (int i = 0; i < n; i++) {
            int c = b[i] & 0xFF;
            if (c == 0) return false;
            if (c < 0x09 || (c > 0x0D && c < 0x20)) control++;
        }
        return control * 100 / n < 2;
    }
}
