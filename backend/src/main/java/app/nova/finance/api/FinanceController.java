package app.nova.finance.api;

import app.nova.finance.application.Categorizer;
import app.nova.finance.application.FinanceService;
import app.nova.finance.domain.Bill;
import app.nova.finance.domain.Budget;
import app.nova.finance.domain.FinanceTransaction;
import app.nova.finance.domain.FinanceTransaction.Direction;
import app.nova.finance.domain.Subscription;
import app.nova.shared.error.ApiException;
import app.nova.shared.security.CurrentUser;
import app.nova.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Amounts are integer minor units (paise). NOVA records money; it never moves it. */
@RestController
@RequestMapping("/api/v1/finance")
@Tag(name = "Finance")
public class FinanceController {

    private static final long MAX_AMOUNT_MINOR = 100_000_000_000L; // ₹100 crore sanity cap

    private final FinanceService service;

    public FinanceController(FinanceService service) {
        this.service = service;
    }

    // ---------- DTOs ----------

    public record TransactionRequest(@NotNull LocalDate occurredOn, @NotNull @Positive @Max(MAX_AMOUNT_MINOR) Long amountMinor,
                                     @NotNull Direction direction, @Size(max = 40) String category, @NotBlank @Size(max = 200) String description) {}

    public record TransactionPatch(LocalDate occurredOn, @Positive @Max(MAX_AMOUNT_MINOR) Long amountMinor, Direction direction,
                                   @Size(min = 1, max = 40) String category, @Size(min = 1, max = 200) String description) {}

    public record TransactionResponse(UUID id, LocalDate occurredOn, long amountMinor, String currency, Direction direction,
                                      String category, String description, String source) {
        static TransactionResponse from(FinanceTransaction t) {
            return new TransactionResponse(t.getId(), t.getOccurredOn(), t.getAmountMinor(), t.getCurrency(), t.getDirection(),
                    t.getCategory(), t.getDescription(), t.getSource().name());
        }
    }

    public record BudgetRequest(@NotBlank @Size(max = 40) String category, @NotNull @Positive @Max(MAX_AMOUNT_MINOR) Long limitMinor) {}

    public record BudgetResponse(UUID id, String category, long limitMinor, String currency) {
        static BudgetResponse from(Budget b) {
            return new BudgetResponse(b.getId(), b.getCategory(), b.getLimitMinor(), b.getCurrency());
        }
    }

    public record SubscriptionRequest(@NotBlank @Size(max = 100) String name, @NotNull @Positive @Max(MAX_AMOUNT_MINOR) Long amountMinor,
                                      @NotNull Subscription.Cadence cadence, @NotNull LocalDate nextChargeOn) {}

    public record SubscriptionPatch(@Size(min = 1, max = 100) String name, @Positive @Max(MAX_AMOUNT_MINOR) Long amountMinor,
                                    Subscription.Cadence cadence, LocalDate nextChargeOn, Boolean cancelled) {}

    public record SubscriptionResponse(UUID id, String name, long amountMinor, String currency, Subscription.Cadence cadence,
                                       LocalDate nextChargeOn, long monthlyMinor, Subscription.Status status) {
        static SubscriptionResponse from(Subscription s, LocalDate today) {
            return new SubscriptionResponse(s.getId(), s.getName(), s.getAmountMinor(), s.getCurrency(), s.getCadence(),
                    s.nextChargeAfter(today), s.getCadence().monthly(s.getAmountMinor()), s.getStatus());
        }
    }

    public record BillRequest(@NotBlank @Size(max = 100) String provider, @NotNull @Positive @Max(MAX_AMOUNT_MINOR) Long amountMinor,
                              @NotNull LocalDate dueOn, @Size(max = 64) String accountRef, @Size(max = 40) String billingPeriod) {}

    public record BillPatch(@NotNull Boolean paid) {}

    public record BillResponse(UUID id, String provider, long amountMinor, String currency, LocalDate dueOn, String billingPeriod,
                               Bill.Status status, LocalDate paidOn, UUID sourceDocumentId, boolean overdue) {
        static BillResponse from(Bill b, LocalDate today) {
            return new BillResponse(b.getId(), b.getProvider(), b.getAmountMinor(), b.getCurrency(), b.getDueOn(), b.getBillingPeriod(),
                    b.getStatus(), b.getPaidOn(), b.getSourceDocumentId(), b.getStatus() == Bill.Status.DUE && b.getDueOn().isBefore(today));
        }
    }

    // ---------- Transactions ----------

    @GetMapping("/transactions")
    public PageResponse<TransactionResponse> transactions(@RequestParam(required = false) LocalDate from,
                                                          @RequestParam(required = false) LocalDate to,
                                                          @RequestParam(required = false) String category,
                                                          @RequestParam(defaultValue = "0") @Min(0) int page,
                                                          @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        UUID user = CurrentUser.id();
        LocalDate t = to != null ? to : service.today(user);
        LocalDate f = from != null ? from : t.minusDays(90);
        if (f.isAfter(t)) throw ApiException.badRequest("'from' must be on or before 'to'.");
        return PageResponse.of(service.search(user, f, t, category == null || category.isBlank() ? null : category,
                PageRequest.of(page, Math.min(size, 200))), TransactionResponse::from);
    }

    @PostMapping("/transactions")
    @ResponseStatus(HttpStatus.CREATED)
    public TransactionResponse addTransaction(@Valid @RequestBody TransactionRequest r) {
        return TransactionResponse.from(service.addTransaction(CurrentUser.id(), r.occurredOn(), r.amountMinor(), r.direction(), r.category(), r.description()));
    }

    @PatchMapping("/transactions/{id}")
    public TransactionResponse editTransaction(@PathVariable UUID id, @Valid @RequestBody TransactionPatch r) {
        return TransactionResponse.from(service.editTransaction(CurrentUser.id(), id, r.occurredOn(), r.amountMinor(), r.direction(), r.category(), r.description()));
    }

    @DeleteMapping("/transactions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteTransaction(@PathVariable UUID id) {
        service.deleteTransaction(CurrentUser.id(), id);
    }

    @PostMapping(path = "/transactions/import", consumes = "multipart/form-data")
    public FinanceService.ImportResult importCsv(@RequestPart("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) throw ApiException.badRequest("Choose a CSV file to import.");
        if (file.getSize() > 5 * 1024 * 1024) throw ApiException.badRequest("CSV files can be at most 5 MB.");
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        if (!name.endsWith(".csv")) throw ApiException.badRequest("Only .csv files can be imported.");
        return service.importCsv(CurrentUser.id(), file.getInputStream());
    }

    @GetMapping("/categories")
    public List<String> categories() {
        return Categorizer.CATEGORIES;
    }

    @GetMapping("/summary")
    public FinanceService.Summary summary(@RequestParam(required = false) YearMonth month) {
        UUID user = CurrentUser.id();
        return service.summary(user, month != null ? month : YearMonth.from(service.today(user)));
    }

    // ---------- Budgets ----------

    @GetMapping("/budgets")
    public List<BudgetResponse> budgets() {
        return service.budgets(CurrentUser.id()).stream().map(BudgetResponse::from).toList();
    }

    @PutMapping("/budgets")
    public BudgetResponse setBudget(@Valid @RequestBody BudgetRequest r) {
        return BudgetResponse.from(service.setBudget(CurrentUser.id(), r.category(), r.limitMinor()));
    }

    @DeleteMapping("/budgets/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteBudget(@PathVariable UUID id) {
        service.deleteBudget(CurrentUser.id(), id);
    }

    // ---------- Subscriptions ----------

    @GetMapping("/subscriptions")
    public List<SubscriptionResponse> subscriptions() {
        UUID user = CurrentUser.id();
        LocalDate today = service.today(user);
        return service.subscriptions(user).stream().map(s -> SubscriptionResponse.from(s, today)).toList();
    }

    @PostMapping("/subscriptions")
    @ResponseStatus(HttpStatus.CREATED)
    public SubscriptionResponse addSubscription(@Valid @RequestBody SubscriptionRequest r) {
        UUID user = CurrentUser.id();
        return SubscriptionResponse.from(service.addSubscription(user, r.name(), r.amountMinor(), r.cadence(), r.nextChargeOn()), service.today(user));
    }

    @PatchMapping("/subscriptions/{id}")
    public SubscriptionResponse editSubscription(@PathVariable UUID id, @Valid @RequestBody SubscriptionPatch r) {
        UUID user = CurrentUser.id();
        return SubscriptionResponse.from(service.editSubscription(user, id, r.name(), r.amountMinor(), r.cadence(), r.nextChargeOn(), r.cancelled()), service.today(user));
    }

    @DeleteMapping("/subscriptions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteSubscription(@PathVariable UUID id) {
        service.deleteSubscription(CurrentUser.id(), id);
    }

    // ---------- Bills ----------

    @GetMapping("/bills")
    public List<BillResponse> bills(@RequestParam(required = false) Bill.Status status) {
        UUID user = CurrentUser.id();
        LocalDate today = service.today(user);
        return service.bills(user, status).stream().map(b -> BillResponse.from(b, today)).toList();
    }

    @PostMapping("/bills")
    @ResponseStatus(HttpStatus.CREATED)
    public BillResponse addBill(@Valid @RequestBody BillRequest r) {
        UUID user = CurrentUser.id();
        return BillResponse.from(service.addBill(user, r.provider(), r.amountMinor(), r.dueOn(), r.accountRef(), r.billingPeriod(), null), service.today(user));
    }

    /** Records whether the user has paid this bill themselves. */
    @PatchMapping("/bills/{id}")
    public BillResponse setPaid(@PathVariable UUID id, @Valid @RequestBody BillPatch r) {
        UUID user = CurrentUser.id();
        return BillResponse.from(service.setBillPaid(user, id, r.paid()), service.today(user));
    }

    @DeleteMapping("/bills/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteBill(@PathVariable UUID id) {
        service.deleteBill(CurrentUser.id(), id);
    }
}
