package app.nova.finance.application;

import app.nova.finance.domain.Bill;
import app.nova.finance.domain.Budget;
import app.nova.finance.domain.FinanceTransaction;
import app.nova.finance.domain.FinanceTransaction.Direction;
import app.nova.finance.domain.FinanceTransaction.Source;
import app.nova.finance.domain.Subscription;
import app.nova.finance.infrastructure.BillRepository;
import app.nova.finance.infrastructure.BudgetRepository;
import app.nova.finance.infrastructure.SubscriptionRepository;
import app.nova.finance.infrastructure.TransactionRepository;
import app.nova.identity.application.UserService;
import app.nova.shared.Ids;
import app.nova.shared.error.ApiException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import app.nova.shared.events.EventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Personal finance tracking. Read/record only: there is no code path that moves money or talks to a bank. */
@Service
public class FinanceService {

    private final TransactionRepository transactions;
    private final BudgetRepository budgets;
    private final SubscriptionRepository subscriptions;
    private final BillRepository bills;
    private final Categorizer categorizer;
    private final CsvImporter csv;
    private final UserService users;
    private final Clock clock;
    private final EventPublisher events;

    public FinanceService(TransactionRepository transactions, BudgetRepository budgets, SubscriptionRepository subscriptions,
                          BillRepository bills, Categorizer categorizer, CsvImporter csv, UserService users, Clock clock, EventPublisher events) {
        this.events = events;
        this.transactions = transactions;
        this.budgets = budgets;
        this.subscriptions = subscriptions;
        this.bills = bills;
        this.categorizer = categorizer;
        this.csv = csv;
        this.users = users;
        this.clock = clock;
    }

    public LocalDate today(UUID userId) {
        return LocalDate.now(clock.withZone(users.zoneOf(userId)));
    }

    // ---------- Transactions ----------

    @Transactional
    public FinanceTransaction addTransaction(UUID userId, LocalDate on, long amountMinor, Direction direction, String category, String description) {
        String cat = category == null || category.isBlank() ? categorizer.suggest(description) : category.trim();
        FinanceTransaction saved = transactions.save(new FinanceTransaction(Ids.newId(clock), userId, on, amountMinor, "INR", direction, cat,
                description.trim(), Source.MANUAL, null, clock.instant()));
        events.publish(userId, "transaction", saved.getId(), "finance.transaction_created", Map.of("direction", direction.name()));
        return saved;
    }

    @Transactional(readOnly = true)
    public Page<FinanceTransaction> search(UUID userId, LocalDate from, LocalDate to, String category, Pageable pageable) {
        return transactions.search(userId, from, to, category, pageable);
    }

    @Transactional
    public FinanceTransaction editTransaction(UUID userId, UUID id, LocalDate on, Long amountMinor, Direction direction, String category, String description) {
        FinanceTransaction t = transactions.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Transaction"));
        t.edit(on, amountMinor, direction, category == null ? null : category.trim(), description == null ? null : description.trim());
        return t;
    }

    @Transactional
    public void deleteTransaction(UUID userId, UUID id) {
        transactions.delete(transactions.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Transaction")));
    }

    public record ImportResult(int imported, int duplicates, List<String> errors) {}

    /** Imports a CSV statement. Each row gets a content fingerprint so re-importing the same file adds nothing. */
    @Transactional
    public ImportResult importCsv(UUID userId, InputStream in) {
        var parsed = csv.parse(in);
        int imported = 0, duplicates = 0;
        Map<String, Integer> seenInFile = new java.util.HashMap<>();
        for (var row : parsed.rows()) {
            String base = row.date() + "|" + row.signedAmountMinor() + "|" + row.description().toLowerCase();
            int occurrence = seenInFile.merge(base, 1, Integer::sum);
            String fingerprint = sha256(base + "|" + occurrence);
            if (transactions.existsByUserIdAndSourceRef(userId, fingerprint)) {
                duplicates++;
                continue;
            }
            Direction dir = row.signedAmountMinor() < 0 ? Direction.EXPENSE : Direction.INCOME;
            String cat = categorizer.suggest(row.description());
            if (dir == Direction.INCOME && cat.equals("Other")) cat = "Income";
            transactions.save(new FinanceTransaction(Ids.newId(clock), userId, row.date(), Math.abs(row.signedAmountMinor()), "INR", dir,
                    cat, row.description(), Source.CSV, fingerprint, clock.instant()));
            imported++;
        }
        if (imported > 0 || duplicates > 0) {
            events.publish(userId, "transaction", null, "finance.transactions_imported",
                    Map.of("imported", imported, "duplicates", duplicates, "errors", parsed.errors().size()));
        }
        return new ImportResult(imported, duplicates, parsed.errors());
    }

    // ---------- Summary ----------

    public record CategorySpend(String category, long spentMinor, Long budgetMinor) {}

    public record MonthTotals(String month, long incomeMinor, long expenseMinor) {}

    public record Summary(String month, long incomeMinor, long expenseMinor, long netMinor, List<CategorySpend> byCategory,
                          List<MonthTotals> trend, long subscriptionsMonthlyMinor, long billsDueMinor, int billsDueCount) {}

    @Transactional(readOnly = true)
    public Summary summary(UUID userId, YearMonth month) {
        List<FinanceTransaction> monthTx = transactions.inRange(userId, month.atDay(1), month.atEndOfMonth());
        long income = sum(monthTx, Direction.INCOME), expense = sum(monthTx, Direction.EXPENSE);
        Map<String, Long> byCat = monthTx.stream().filter(t -> t.getDirection() == Direction.EXPENSE)
                .collect(Collectors.groupingBy(FinanceTransaction::getCategory, Collectors.summingLong(FinanceTransaction::getAmountMinor)));
        Map<String, Long> budgetByCat = budgets.findByUserIdOrderByCategory(userId).stream()
                .collect(Collectors.toMap(Budget::getCategory, Budget::getLimitMinor));
        Map<String, CategorySpend> cats = new LinkedHashMap<>();
        byCat.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .forEach(e -> cats.put(e.getKey(), new CategorySpend(e.getKey(), e.getValue(), budgetByCat.get(e.getKey()))));
        budgetByCat.forEach((c, limit) -> cats.putIfAbsent(c, new CategorySpend(c, 0, limit)));

        YearMonth first = month.minusMonths(5);
        List<FinanceTransaction> sixMonths = transactions.inRange(userId, first.atDay(1), month.atEndOfMonth());
        TreeMap<YearMonth, long[]> trend = new TreeMap<>();
        for (int i = 0; i < 6; i++) trend.put(first.plusMonths(i), new long[2]);
        for (FinanceTransaction t : sixMonths) {
            long[] v = trend.get(YearMonth.from(t.getOccurredOn()));
            if (v != null) v[t.getDirection() == Direction.INCOME ? 0 : 1] += t.getAmountMinor();
        }

        long subsMonthly = subscriptions.findByUserIdOrderByNextChargeOn(userId).stream()
                .filter(s -> s.getStatus() == Subscription.Status.ACTIVE).mapToLong(s -> s.getCadence().monthly(s.getAmountMinor())).sum();
        List<Bill> due = bills.findByUserIdAndStatusOrderByDueOn(userId, Bill.Status.DUE);
        return new Summary(month.toString(), income, expense, income - expense, List.copyOf(cats.values()),
                trend.entrySet().stream().map(e -> new MonthTotals(e.getKey().toString(), e.getValue()[0], e.getValue()[1])).toList(),
                subsMonthly, due.stream().mapToLong(Bill::getAmountMinor).sum(), due.size());
    }

    // ---------- Budgets ----------

    @Transactional(readOnly = true)
    public List<Budget> budgets(UUID userId) {
        return budgets.findByUserIdOrderByCategory(userId);
    }

    /** Creates or replaces the monthly budget for a category. */
    @Transactional
    public Budget setBudget(UUID userId, String category, long limitMinor) {
        String cat = category.trim();
        Budget saved = budgets.findByUserIdAndCategory(userId, cat).map(b -> {
            b.setLimitMinor(limitMinor);
            return b;
        }).orElseGet(() -> budgets.save(new Budget(Ids.newId(clock), userId, cat, limitMinor, "INR", clock.instant())));
        events.publish(userId, "budget", saved.getId(), "finance.budget_set");
        return saved;
    }

    @Transactional
    public void deleteBudget(UUID userId, UUID id) {
        budgets.delete(budgets.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Budget")));
    }

    // ---------- Subscriptions ----------

    @Transactional(readOnly = true)
    public List<Subscription> subscriptions(UUID userId) {
        return subscriptions.findByUserIdOrderByNextChargeOn(userId);
    }

    @Transactional
    public Subscription addSubscription(UUID userId, String name, long amountMinor, Subscription.Cadence cadence, LocalDate next) {
        return subscriptions.save(new Subscription(Ids.newId(clock), userId, name.trim(), amountMinor, "INR", cadence, next, clock.instant()));
    }

    @Transactional
    public Subscription editSubscription(UUID userId, UUID id, String name, Long amountMinor, Subscription.Cadence cadence, LocalDate next, Boolean cancelled) {
        Subscription s = subscriptions.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Subscription"));
        s.edit(name == null ? null : name.trim(), amountMinor, cadence, next);
        if (Boolean.TRUE.equals(cancelled)) s.cancel();
        return s;
    }

    @Transactional
    public void deleteSubscription(UUID userId, UUID id) {
        subscriptions.delete(subscriptions.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Subscription")));
    }

    // ---------- Bills ----------

    @Transactional(readOnly = true)
    public List<Bill> bills(UUID userId, Bill.Status status) {
        return status == null ? bills.findByUserIdOrderByDueOn(userId) : bills.findByUserIdAndStatusOrderByDueOn(userId, status);
    }

    /**
     * Adds a bill. When provider + account reference + billing period are known, the same bill is never stored twice
     * (the account number itself is hashed, not stored).
     */
    @Transactional
    public Bill addBill(UUID userId, String provider, long amountMinor, LocalDate dueOn, String accountRef, String billingPeriod, UUID sourceDocumentId) {
        String refHash = accountRef == null || accountRef.isBlank() ? null : sha256(userId + "|" + accountRef.replaceAll("\\s", "").toUpperCase());
        String period = billingPeriod == null || billingPeriod.isBlank() ? null : billingPeriod.trim();
        String prov = provider.trim();
        if (refHash != null && period != null) {
            var existing = bills.findByUserIdAndProviderAndAccountRefHashAndBillingPeriod(userId, prov, refHash, period);
            if (existing.isPresent()) throw ApiException.conflict("This bill is already recorded.");
        }
        Bill b = new Bill(Ids.newId(clock), userId, prov, amountMinor, "INR", dueOn, clock.instant());
        b.setAccountRefHash(refHash);
        b.setBillingPeriod(period);
        b.setSourceDocumentId(sourceDocumentId);
        Bill saved;
        try {
            saved = bills.saveAndFlush(b);
        } catch (DataIntegrityViolationException e) {
            // Only the duplicate-bill unique index means "already recorded"; anything else (e.g. the source document
            // was deleted meanwhile) is a real error.
            if (String.valueOf(e.getMostSpecificCause().getMessage()).contains("bill_dedupe_idx")) throw ApiException.conflict("This bill is already recorded.");
            throw e;
        }
        events.publish(userId, "bill", saved.getId(), "finance.bill_created",
                Map.of("dueOn", dueOn.toString(), "fromDocument", sourceDocumentId != null));
        return saved;
    }

    @Transactional(readOnly = true)
    public Optional<Bill> bill(UUID userId, UUID id) {
        return bills.findByIdAndUserId(id, userId);
    }

    /** The bill that was recorded from this document, if any. */
    @Transactional(readOnly = true)
    public Optional<Bill> billFromDocument(UUID userId, UUID documentId) {
        return bills.findFirstByUserIdAndSourceDocumentIdOrderByCreatedAt(userId, documentId);
    }

    /** An already-recorded bill with the same provider, account and billing period (the same rule addBill enforces). */
    @Transactional(readOnly = true)
    public Optional<Bill> findDuplicateBill(UUID userId, String provider, String accountRef, String billingPeriod) {
        if (provider == null || accountRef == null || accountRef.isBlank() || billingPeriod == null || billingPeriod.isBlank()) return Optional.empty();
        String refHash = sha256(userId + "|" + accountRef.replaceAll("\\s", "").toUpperCase());
        return bills.findByUserIdAndProviderAndAccountRefHashAndBillingPeriod(userId, provider.trim(), refHash, billingPeriod.trim());
    }

    /** Records that the user paid the bill themselves (NOVA does not pay bills). */
    @Transactional
    public Bill setBillPaid(UUID userId, UUID id, boolean paid) {
        Bill b = bills.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Bill"));
        boolean changed = paid != (b.getStatus() == Bill.Status.PAID);
        if (paid) b.markPaid(today(userId));
        else b.markDue();
        if (changed) events.publish(userId, "bill", b.getId(), paid ? "finance.bill_paid" : "finance.bill_unpaid");
        return b;
    }

    @Transactional
    public void deleteBill(UUID userId, UUID id) {
        bills.delete(bills.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Bill")));
    }

    private static long sum(List<FinanceTransaction> list, Direction d) {
        return list.stream().filter(t -> t.getDirection() == d).mapToLong(FinanceTransaction::getAmountMinor).sum();
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
