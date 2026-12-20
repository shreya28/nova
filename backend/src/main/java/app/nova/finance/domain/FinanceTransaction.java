package app.nova.finance.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** A money movement the user recorded or imported. Amounts are integer minor units (paise for INR). NOVA never moves money. */
@Entity
@Table(name = "finance_transaction")
public class FinanceTransaction {

    public enum Direction { INCOME, EXPENSE }
    public enum Source { MANUAL, CSV, DOCUMENT }

    @Id
    private UUID id;
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;
    @Column(name = "occurred_on", nullable = false)
    private LocalDate occurredOn;
    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;
    @Column(nullable = false, length = 3)
    private String currency;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Direction direction;
    @Column(nullable = false)
    private String category;
    @Column(nullable = false)
    private String description;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Source source;
    @Column(name = "source_ref")
    private String sourceRef;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected FinanceTransaction() {}

    public FinanceTransaction(UUID id, UUID userId, LocalDate occurredOn, long amountMinor, String currency, Direction direction,
                              String category, String description, Source source, String sourceRef, Instant now) {
        if (amountMinor <= 0) throw new IllegalArgumentException("amount must be positive");
        this.id = id;
        this.userId = userId;
        this.occurredOn = occurredOn;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.direction = direction;
        this.category = category;
        this.description = description;
        this.source = source;
        this.sourceRef = sourceRef;
        this.createdAt = now;
    }

    public void edit(LocalDate occurredOn, Long amountMinor, Direction direction, String category, String description) {
        if (occurredOn != null) this.occurredOn = occurredOn;
        if (amountMinor != null) {
            if (amountMinor <= 0) throw new IllegalArgumentException("amount must be positive");
            this.amountMinor = amountMinor;
        }
        if (direction != null) this.direction = direction;
        if (category != null) this.category = category;
        if (description != null) this.description = description;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public LocalDate getOccurredOn() { return occurredOn; }
    public long getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }
    public Direction getDirection() { return direction; }
    public String getCategory() { return category; }
    public String getDescription() { return description; }
    public Source getSource() { return source; }
    public String getSourceRef() { return sourceRef; }
    public Instant getCreatedAt() { return createdAt; }
}
