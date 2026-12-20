package app.nova.tasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.nova.documents.application.DocumentAnalyzer;
import app.nova.finance.application.Categorizer;
import app.nova.finance.application.CsvImporter;
import app.nova.finance.application.Money;
import app.nova.shared.error.ApiException;
import app.nova.tasks.application.TaskTextParser;
import app.nova.tasks.domain.Recurrence;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;

/** Pure unit tests for the deterministic parsers and rules in Phase 3. */
class ModuleUnitTests {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    // Sunday 20 Dec 2026, 10:00 IST
    private static final ZonedDateTime NOW = ZonedDateTime.of(2026, 12, 20, 10, 0, 0, 0, IST);
    private final TaskTextParser parser = new TaskTextParser();

    @Test
    void parsesRelativeDateTimePriorityAndDuration() {
        var p = parser.parse("Pay electricity bill tomorrow at 9am !high ~15m", NOW);
        assertThat(p.title()).isEqualTo("Pay electricity bill");
        assertThat(p.dueAt()).isEqualTo(ZonedDateTime.of(2026, 12, 21, 9, 0, 0, 0, IST));
        assertThat(p.priority()).isEqualTo(1);
        assertThat(p.estimatedMinutes()).isEqualTo(15);
    }

    @Test
    void parsesWeekdaysRecurrenceAndExplicitDates() {
        var friday = parser.parse("Team lunch friday 1:30pm", NOW);
        assertThat(friday.dueAt().getDayOfWeek()).isEqualTo(DayOfWeek.FRIDAY);
        assertThat(friday.dueAt().toLocalTime()).isEqualTo(LocalTime.of(13, 30));
        assertThat(friday.title()).isEqualTo("Team lunch");

        var monthly = parser.parse("Pay rent every month p2", NOW);
        assertThat(monthly.recurrenceRule()).isEqualTo("FREQ=MONTHLY");
        assertThat(monthly.priority()).isEqualTo(2);
        assertThat(monthly.dueAt()).isNull();

        assertThat(parser.parse("File ITR on 31 Jul", NOW).dueAt().toLocalDate()).isEqualTo(LocalDate.of(2027, 7, 31));
        assertThat(parser.parse("Renew licence 2027-03-05", NOW).dueAt().toLocalDate()).isEqualTo(LocalDate.of(2027, 3, 5));
        assertThat(parser.parse("Follow up in 3 days", NOW).dueAt().toLocalDate()).isEqualTo(LocalDate.of(2026, 12, 23));
        var every3 = parser.parse("Water plants every 3 days", NOW);
        assertThat(every3.title()).isEqualTo("Water plants");
        assertThat(every3.recurrenceRule()).isEqualTo("FREQ=DAILY;INTERVAL=3");
        assertThat(parser.parse("Payslip review every other week", NOW).recurrenceRule()).isEqualTo("FREQ=WEEKLY;INTERVAL=2");
        assertThat(parser.parse("Stand-up daily", NOW).recurrenceRule()).isEqualTo("FREQ=DAILY");
        assertThat(parser.parse("Just a plain task", NOW).dueAt()).isNull();
        assertThat(parser.parse("tomorrow", NOW).title()).isEqualTo("tomorrow");
    }

    @Test
    void recurrenceUsesUserLocalCalendar() {
        Instant jan31 = ZonedDateTime.of(2027, 1, 31, 9, 0, 0, 0, IST).toInstant();
        assertThat(Recurrence.next("FREQ=MONTHLY", jan31, IST)).isEqualTo(ZonedDateTime.of(2027, 2, 28, 9, 0, 0, 0, IST).toInstant());
        assertThat(Recurrence.next("FREQ=WEEKLY;INTERVAL=2", jan31, IST)).isEqualTo(ZonedDateTime.of(2027, 2, 14, 9, 0, 0, 0, IST).toInstant());
        assertThat(Recurrence.isValid("FREQ=YEARLY")).isFalse();
        assertThat(Recurrence.isValid("FREQ=DAILY;INTERVAL=0")).isFalse();
    }

    @Test
    void moneyParsesIndianFormatsExactly() {
        assertThat(Money.parseMinor("1,23,456.50")).isEqualTo(12_345_650);
        assertThat(Money.parseMinor("₹499")).isEqualTo(49_900);
        assertThat(Money.parseMinor("Rs. 1,200")).isEqualTo(120_000);
        assertThat(Money.parseMinor("(250.00)")).isEqualTo(-25_000);
        assertThat(Money.parseMinor("0.1")).isEqualTo(10);
        assertThatThrownBy(() -> Money.parseMinor("abc")).isInstanceOf(ApiException.class);
    }

    @Test
    void categorizerMatchesWholeWordsOnly() {
        Categorizer c = new Categorizer();
        assertThat(c.suggest("ZOMATO ORDER #88")).isEqualTo("Dining");
        assertThat(c.suggest("Monthly rent to landlord")).isEqualTo("Rent");
        assertThat(c.suggest("current account fee")).isEqualTo("Other");
        assertThat(c.suggest("Uber trip")).isEqualTo("Transport");
    }

    @Test
    void csvSupportsSingleAmountColumnAndQuotedFields() {
        String csv = "Date,Description,Amount\n2026-12-01,\"Cafe, \"\"The Brew\"\"\",-180.00\n15-12-2026,Refund,250\n";
        var r = new CsvImporter().parse(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
        assertThat(r.errors()).isEmpty();
        assertThat(r.rows()).hasSize(2);
        assertThat(r.rows().get(0).description()).isEqualTo("Cafe, \"The Brew\"");
        assertThat(r.rows().get(0).signedAmountMinor()).isEqualTo(-18_000);
        assertThat(r.rows().get(1).date()).isEqualTo(LocalDate.of(2026, 12, 15));
        assertThatThrownBy(() -> new CsvImporter().parse(new ByteArrayInputStream("a,b\n1,2".getBytes(StandardCharsets.UTF_8))))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void documentAnalyzerDetectsBytesAndClassifies() {
        DocumentAnalyzer a = new DocumentAnalyzer();
        assertThat(a.detect("%PDF-1.7".getBytes(StandardCharsets.US_ASCII), "x.txt")).isEqualTo(DocumentAnalyzer.Kind.PDF);
        assertThat(a.detect(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0}, "x.pdf")).isEqualTo(DocumentAnalyzer.Kind.JPEG);
        assertThat(a.detect("a,b\n1,2".getBytes(StandardCharsets.UTF_8), "data.CSV")).isEqualTo(DocumentAnalyzer.Kind.CSV);
        assertThat(a.detect(new byte[] {0, 1, 2, 3}, "x.txt")).isNull();
        assertThat(a.classify("scan.pdf", "TAX INVOICE GSTIN 33ABCDE CGST SGST").type()).isEqualTo("INVOICE");
        assertThat(a.classify("notes.txt", "groceries list").type()).isEqualTo("OTHER");
        assertThat(a.classify("notes.txt", "groceries list").confidence()).isZero();
    }
}
