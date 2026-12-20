package app.nova.documents;

import static org.assertj.core.api.Assertions.assertThat;

import app.nova.support.ApiClient;
import app.nova.support.IntegrationTest;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

class DocumentsIntegrationTest extends IntegrationTest {

    /** A sample electricity bill PDF (fictional provider and numbers). */
    static byte[] samplePdf(String... lines) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                for (String l : lines) {
                    cs.showText(l);
                    cs.newLineAtOffset(0, -18);
                }
                cs.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    @Test
    void pdfUploadExtractsTextClassifiesAndIsSearchable() throws IOException {
        ApiClient c = registeredClient();
        byte[] pdf = samplePdf("City Power Distribution Ltd", "Electricity Bill", "Consumer No: 000123",
                "Billing Period: Dec 2026", "Units consumed: 212", "Amount Due: Rs. 1,840.00", "Due Date: 15/01/2027");
        var up = c.upload("/api/v1/documents", "power-dec.pdf", "application/pdf", pdf);
        assertThat(up.status()).as(up.body()).isEqualTo(201);
        var doc = up.json().get("document");
        assertThat(doc.get("mimeType").asString()).isEqualTo("application/pdf");
        assertThat(doc.get("status").asString()).isEqualTo("PROCESSED");
        assertThat(doc.get("documentType").asString()).isEqualTo("BILL");
        assertThat(doc.get("typeConfidence").asDouble()).isGreaterThan(0.8);
        String id = doc.get("id").asString();

        var dup = c.upload("/api/v1/documents", "copy.pdf", "application/pdf", pdf);
        assertThat(dup.status()).isEqualTo(200);
        assertThat(dup.json().get("duplicate").asBoolean()).isTrue();
        assertThat(dup.json().get("document").get("id").asString()).isEqualTo(id);

        var hits = c.get("/api/v1/documents/search?q=electricity%20units");
        assertThat(hits.json().size()).isEqualTo(1);
        assertThat(hits.json().get(0).get("snippet").asString()).contains("«");
        var text = c.send("GET", "/api/v1/documents/" + id + "/text", null, java.util.Map.of("Accept", "application/json"));
        assertThat(text.status()).isEqualTo(200);
        assertThat(text.json().get("text").asString()).contains("Amount Due");

        var content = c.get("/api/v1/documents/" + id + "/content");
        assertThat(content.status()).isEqualTo(200);
        assertThat(content.header("Content-Disposition")).startsWith("attachment");
        assertThat(content.header("Content-Type")).isEqualTo("application/pdf");

        assertThat(c.patch("/api/v1/documents/" + id, "{\"documentType\":\"INVOICE\"}").json().get("documentType").asString()).isEqualTo("INVOICE");
        assertThat(c.patch("/api/v1/documents/" + id, "{\"documentType\":\"NOPE\"}").status()).isEqualTo(400);
        assertThat(c.delete("/api/v1/documents/" + id).status()).isEqualTo(204);
        assertThat(c.get("/api/v1/documents/" + id).status()).isEqualTo(404);
    }

    @Test
    void contentTypeIsDetectedFromBytesNotClaims() {
        ApiClient c = registeredClient();
        // Executable bytes claiming to be a PDF are rejected.
        byte[] exe = {'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0, 4, 0, 0, 0, (byte) 0xFF, (byte) 0xFF};
        assertThat(c.upload("/api/v1/documents", "invoice.pdf", "application/pdf", exe).status()).isEqualTo(400);
        // HTML uploaded as "text" is stored and served as text/plain attachment, never text/html.
        var html = c.upload("/api/v1/documents", "<script>x.html", "text/html",
                "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8));
        assertThat(html.status()).isEqualTo(201);
        assertThat(html.json().get("document").get("mimeType").asString()).isEqualTo("text/plain");
        assertThat(html.json().get("document").get("filename").asString()).doesNotContain("<");
    }

    @Test
    void deletingAccountErasesStoredFiles(@org.springframework.beans.factory.annotation.Value("${nova.storage.documents-dir}") String dir) throws IOException {
        ApiClient c = registeredClient();
        String userId = c.get("/api/v1/me").json().get("id").asString();
        c.upload("/api/v1/documents", "note.txt", "text/plain", "private note".getBytes(StandardCharsets.UTF_8));
        java.nio.file.Path folder = java.nio.file.Path.of(dir).toAbsolutePath().normalize().resolve(userId);
        assertThat(java.nio.file.Files.list(folder).count()).isEqualTo(1);
        assertThat(c.delete("/api/v1/me").status()).isEqualTo(204);
        assertThat(java.nio.file.Files.exists(folder)).isFalse();
    }

    @Test
    void imageIsStoredAndMarkedForOcr() {
        ApiClient c = registeredClient();
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R'};
        var up = c.upload("/api/v1/documents", "receipt.png", "image/png", png);
        assertThat(up.status()).isEqualTo(201);
        assertThat(up.json().get("document").get("status").asString()).isEqualTo("NEEDS_OCR");
        assertThat(up.json().get("document").get("documentType").asString()).isEqualTo("RECEIPT");
    }
}
