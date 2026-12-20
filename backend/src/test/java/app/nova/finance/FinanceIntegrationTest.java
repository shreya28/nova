package app.nova.finance;

import static org.assertj.core.api.Assertions.assertThat;

import app.nova.support.ApiClient;
import app.nova.support.IntegrationTest;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class FinanceIntegrationTest extends IntegrationTest {

    // Sample data only — no real people or accounts.
    private static final String STATEMENT = """
            Txn Date,Narration,Withdrawal Amt,Deposit Amt
            01/11/2026,SALARY CREDIT ACME LTD,,"85,000.00"
            02/11/2026,SWIGGY ORDER 1234,450.50,
            03/11/2026,BIGBASKET GROCERIES,"2,310.00",
            03/11/2026,NETFLIX SUBSCRIPTION,649.00,
            04/11/2026,not a date row,abc,
            """;

    @Test
    void csvImportCategorisesAndIsIdempotent() {
        ApiClient c = registeredClient();
        byte[] csv = STATEMENT.getBytes(StandardCharsets.UTF_8);
        var first = c.upload("/api/v1/finance/transactions/import", "statement.csv", "text/csv", csv);
        assertThat(first.status()).as(first.body()).isEqualTo(200);
        assertThat(first.json().get("imported").asInt()).isEqualTo(4);
        assertThat(first.json().get("errors").size()).isEqualTo(1);
        assertThat(first.json().get("errors").get(0).asString()).startsWith("Line 6");

        var again = c.upload("/api/v1/finance/transactions/import", "statement.csv", "text/csv", csv);
        assertThat(again.json().get("imported").asInt()).isZero();
        assertThat(again.json().get("duplicates").asInt()).isEqualTo(4);

        var tx = c.get("/api/v1/finance/transactions?from=2026-11-01&to=2026-11-30");
        assertThat(tx.json().get("totalItems").asLong()).isEqualTo(4);
        var summary = c.get("/api/v1/finance/summary?month=2026-11").json();
        assertThat(summary.get("incomeMinor").asLong()).isEqualTo(8_500_000);
        assertThat(summary.get("expenseMinor").asLong()).isEqualTo(45_050 + 231_000 + 64_900);
        assertThat(summary.get("byCategory").get(0).get("category").asString()).isEqualTo("Groceries");
        assertThat(summary.get("trend").size()).isEqualTo(6);
    }

    @Test
    void manualTransactionsBudgetsAndSummary() {
        ApiClient c = registeredClient();
        var t = c.post("/api/v1/finance/transactions", """
                {"occurredOn":"2026-12-05","amountMinor":120000,"direction":"EXPENSE","description":"Uber to airport"}""");
        assertThat(t.status()).as(t.body()).isEqualTo(201);
        assertThat(t.json().get("category").asString()).isEqualTo("Transport");
        assertThat(c.put("/api/v1/finance/budgets", "{\"category\":\"Transport\",\"limitMinor\":500000}", java.util.Map.of()).status()).isEqualTo(200);
        assertThat(c.put("/api/v1/finance/budgets", "{\"category\":\"Transport\",\"limitMinor\":300000}", java.util.Map.of()).json().get("limitMinor").asLong())
                .isEqualTo(300000);
        assertThat(c.get("/api/v1/finance/budgets").json().size()).isEqualTo(1);
        var cat = c.get("/api/v1/finance/summary?month=2026-12").json().get("byCategory").get(0);
        assertThat(cat.get("spentMinor").asLong()).isEqualTo(120000);
        assertThat(cat.get("budgetMinor").asLong()).isEqualTo(300000);

        assertThat(c.post("/api/v1/finance/transactions", """
                {"occurredOn":"2026-12-05","amountMinor":-5,"direction":"EXPENSE","description":"neg"}""").status()).isEqualTo(400);
    }

    @Test
    void billsDedupeAndArePaidOnlyByUserRecord() {
        ApiClient c = registeredClient();
        String bill = """
                {"provider":"City Power","amountMinor":184000,"dueOn":"2027-01-15","accountRef":"0123 4567","billingPeriod":"2026-12"}""";
        var b = c.post("/api/v1/finance/bills", bill);
        assertThat(b.status()).as(b.body()).isEqualTo(201);
        assertThat(b.body()).doesNotContain("0123").doesNotContain("accountRef");
        assertThat(c.post("/api/v1/finance/bills", bill.replace("0123 4567", "01234567")).status()).isEqualTo(409);

        String id = b.json().get("id").asString();
        var paid = c.patch("/api/v1/finance/bills/" + id, "{\"paid\":true}");
        assertThat(paid.json().get("status").asString()).isEqualTo("PAID");
        assertThat(paid.json().get("paidOn").isNull()).isFalse();
        assertThat(c.get("/api/v1/finance/bills?status=DUE").json().size()).isZero();
    }

    @Test
    void subscriptionsReportMonthlyCost() {
        ApiClient c = registeredClient();
        var s = c.post("/api/v1/finance/subscriptions", """
                {"name":"Music","amountMinor":119000,"cadence":"YEARLY","nextChargeOn":"2027-03-01"}""");
        assertThat(s.status()).as(s.body()).isEqualTo(201);
        assertThat(s.json().get("monthlyMinor").asLong()).isEqualTo(9917);
        String id = s.json().get("id").asString();
        assertThat(c.patch("/api/v1/finance/subscriptions/" + id, "{\"cancelled\":true}").json().get("status").asString()).isEqualTo("CANCELLED");
    }
}
