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

@Entity
@Table(name = "subscription")
public class Subscription {

    public enum Cadence {
        WEEKLY, MONTHLY, YEARLY;

        public LocalDate advance(LocalDate d) {
            return switch (this) {
                case WEEKLY -> d.plusWeeks(1);
                case MONTHLY -> d.plusMonths(1);
                case YEARLY -> d.plusYears(1);
            };
        }

        /** Approximate monthly cost in minor units, for summaries. */
        public long monthly(long amountMinor) {
            return switch (this) {
                case WEEKLY -> Math.round(amountMinor * 52 / 12.0);
                case MONTHLY -> amountMinor;
                case YEARLY -> Math.round(amountMinor / 12.0);
            };
        }
    }

    public enum Status { ACTIVE, CANCELLED }

    @Id
    private UUID id;
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;
    @Column(nullable = false)
    private String name;
    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;
    @Column(nullable = false, length = 3)
    private String currency;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Cadence cadence;
    @Column(name = "next_charge_on", nullable = false)
    private LocalDate nextChargeOn;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Subscription() {}

    public Subscription(UUID id, UUID userId, String name, long amountMinor, String currency, Cadence cadence, LocalDate nextChargeOn, Instant now) {
        if (amountMinor <= 0) throw new IllegalArgumentException("amount must be positive");
        this.id = id;
        this.userId = userId;
        this.name = name;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.cadence = cadence;
        this.nextChargeOn = nextChargeOn;
        this.status = Status.ACTIVE;
        this.createdAt = now;
    }

    /** Rolls nextChargeOn forward past {@code today} (used when listing, so stale dates stay meaningful). */
    public LocalDate nextChargeAfter(LocalDate today) {
        LocalDate d = nextChargeOn;
        while (d.isBefore(today)) d = cadence.advance(d);
        return d;
    }

    public void cancel() { this.status = Status.CANCELLED; }
    public void edit(String name, Long amountMinor, Cadence cadence, LocalDate nextChargeOn) {
        if (name != null) this.name = name;
        if (amountMinor != null) {
            if (amountMinor <= 0) throw new IllegalArgumentException("amount must be positive");
            this.amountMinor = amountMinor;
        }
        if (cadence != null) this.cadence = cadence;
        if (nextChargeOn != null) this.nextChargeOn = nextChargeOn;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getName() { return name; }
    public long getAmountMinor() { return amountMinor; }
    public String getCurrency() { return currency; }
    public Cadence getCadence() { return cadence; }
    public LocalDate getNextChargeOn() { return nextChargeOn; }
    public Status getStatus() { return status; }
}
