package app.nova.pipelines;

import static org.assertj.core.api.Assertions.assertThat;

import app.nova.pipelines.application.BillExtractor;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** Rule-based bill extraction on fictional sample bills. */
class BillExtractorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

    private static java.util.List<String> codes(BillExtractor.Result r) {
        return r.issues().stream().map(BillExtractor.Issue::code).toList();
    }

    @Test
    void readsATypicalIndianElectricityBill() {
        var r = BillExtractor.extract("""
                City Power Distribution Ltd
                Electricity Bill
                Consumer No: 0001 2345
                Billing Period: 01/11/2026 to 30/11/2026
                Units consumed: 212
                Amount Due: Rs. 1,840.50
                Due Date: 15/01/2027
                """, TODAY);
        assertThat(r.valid()).as(r.issues().toString()).isTrue();
        var f = r.fields();
        assertThat(f.provider()).isEqualTo("City Power Distribution Ltd");
        assertThat(f.providerGuessed()).isTrue();
        assertThat(f.amountMinor()).isEqualTo(184050);
        assertThat(f.currency()).isEqualTo("INR");
        assertThat(f.dueOn()).isEqualTo(LocalDate.of(2027, 1, 15));
        assertThat(f.accountRef()).isEqualTo("00012345");
        assertThat(f.billingPeriod()).isEqualTo("2026-11");
    }

    @Test
    void prefersTheMostSpecificAmountAndReadsLakhCommasAndWordDates() {
        var r = BillExtractor.extract("""
                Biller: Sample Broadband Pvt Ltd
                Account Number: BB-77821
                Previous balance amount ₹ 500.00
                Bill Month: December 2026
                Total Amount Due (₹): 1,23,456.7
                Pay by 5th Jan 2027
                """, TODAY);
        assertThat(r.valid()).as(r.issues().toString()).isTrue();
        assertThat(r.fields().provider()).isEqualTo("Sample Broadband Pvt Ltd");
        assertThat(r.fields().providerGuessed()).isFalse();
        assertThat(r.fields().amountMinor()).isEqualTo(12345670);
        assertThat(r.fields().dueOn()).isEqualTo(LocalDate.of(2027, 1, 5));
        assertThat(r.fields().accountRef()).isEqualTo("BB-77821");
        assertThat(r.fields().billingPeriod()).isEqualTo("2026-12");
    }

    @Test
    void reportsMissingAndImplausibleFieldsInsteadOfGuessing() {
        assertThat(codes(BillExtractor.extract(null, TODAY))).containsExactly("NO_TEXT");
        assertThat(codes(BillExtractor.extract("Tax Invoice\nThank you for your business.", TODAY)))
                .containsExactlyInAnyOrder("MISSING_PROVIDER", "MISSING_AMOUNT", "MISSING_DUE_DATE");
        assertThat(codes(BillExtractor.extract("Sample Water Board\nAmount Due: Rs. 0.00\nDue Date: 10/01/2027", TODAY))).containsExactly("INVALID_AMOUNT");
        assertThat(codes(BillExtractor.extract("Sample Water Board\nAmount Due: Rs. 99,00,00,000\nDue Date: 10/01/2027", TODAY))).containsExactly("INVALID_AMOUNT");
        assertThat(codes(BillExtractor.extract("Sample Water Board\nAmount Due: Rs. 450\nDue Date: 10/01/2031", TODAY))).containsExactly("IMPLAUSIBLE_DUE_DATE");
        assertThat(codes(BillExtractor.extract("Sample Water Board\nAmount Due: Rs. 450\nDue Date: 31/02/2027", TODAY))).containsExactly("MISSING_DUE_DATE");
        assertThat(codes(BillExtractor.extract("Sample Cloud Inc\nAmount due: USD 12.00\nDue date: 2027-01-03", TODAY))).containsExactly("UNSUPPORTED_CURRENCY");
    }

    @Test
    void longRunsOfSpacesAndLookalikeLabelsAreHandledQuicklyAndCorrectly() {
        String padded = "Sample Power Co\nAmount" + " ".repeat(10_000) + "x\nAmount Due:" + " ".repeat(5_000) + "Rs. 1,200\nDue Date: 10/01/2027";
        long t0 = System.nanoTime();
        var r = BillExtractor.extract(padded, TODAY);
        assertThat((System.nanoTime() - t0) / 1_000_000).isLessThan(500);
        assertThat(r.fields().amountMinor()).isEqualTo(120000);

        var acct = BillExtractor.extract("Sample Power Co\nImportant account notice: rates change\nAccount No: 12345678\nAmount Due: Rs. 10\nDue Date: 10/01/2027", TODAY);
        assertThat(acct.fields().accountRef()).isEqualTo("12345678");
        var period = BillExtractor.extract("Sample Power Co\nBilling month: Nov 2026, due Dec 15, 2026\nAmount Due: Rs. 10\nDue Date: 10/01/2027", TODAY);
        assertThat(period.fields().billingPeriod()).isEqualTo("2026-11");
        assertThat(BillExtractor.normalisePeriod("Dec '26")).isEqualTo("2026-12");
        // An amount on the line after its label is still found.
        assertThat(BillExtractor.extract("Sample Power Co\nAmount Due\nRs. 640\nDue Date: 10/01/2027", TODAY).fields().amountMinor()).isEqualTo(64000);
    }

    @Test
    void assumesRupeesOnlyWhenNoCurrencyIsWrittenAndSaysSo() {
        var r = BillExtractor.extract("Sample Gas Agency\nAmount payable 820\nDue on Jan 9, 2027", TODAY);
        assertThat(r.valid()).as(r.issues().toString()).isTrue();
        assertThat(r.fields().currencyAssumed()).isTrue();
        assertThat(r.fields().amountMinor()).isEqualTo(82000);
        assertThat(r.fields().dueOn()).isEqualTo(LocalDate.of(2027, 1, 9));
    }
}
