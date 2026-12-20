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

/**
 * A bill the user owes. "Mark paid" only records that the user paid it themselves — NOVA never initiates payments.
 * accountRefHash stores a SHA-256 of the provider account number, never the number itself.
 */
@Entity
@Table(name = "bill")
public class Bill {

    public enum Status { DUE, PAID }

    @Id
    private UUID id;
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;
    @Column(nullable = false)
    private String provider;
    @Column(name = "account_ref_hash")
    private String accountRefHash;
    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "due_on", nullable = false)
    private LocalDate dueOn;
    @Column(name = "billing_period")
    private String billingPeriod;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @Column(name = "paid_on")
    private LocalDate paidOn;
    @Column(name = "source_document_id")
    private UUID sourceDocumentId;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Bill() {}

    public Bill(UUID id, UUID userId, String provider, long amountMinor, String currency, LocalDate dueOn, Instant now) {
        if (amountMinor <= 0) throw new IllegalArgumentException("amount must be positive");
        this.id = id;
        this.userId = userId;
        this.provider = provider;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.dueOn = dueOn;
        this.status = Status.DUE;
        this.createdAt = now;
    }

    public void markPaid(LocalDate on) {
        this.status = Status.PAID;
        this.paidOn = on;
    }

    public void markDue() {
        this.status = Status.DUE;
        this.paidOn = null;
    }

    public void setAccountRefHash(String h) { this.accountRefHash = h; }
    public void setBillingPeriod(String p) { this.billingPeriod = p; }
    public void setSourceDocumentId(UUID id) { this.sourceDocumentId = id; }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getProvider() { return provider; }
    public String getAccountRefHash() { return accountRefHash; }
    public long getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }
    public LocalDate getDueOn() { return dueOn; }
    public String getBillingPeriod() { return billingPeriod; }
    public Status getStatus() { return status; }
    public LocalDate getPaidOn() { return paidOn; }
    public UUID getSourceDocumentId() { return sourceDocumentId; }
}
