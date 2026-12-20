package app.nova.finance.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Monthly spending limit for one category. */
@Entity
@Table(name = "budget")
public class Budget {

    @Id
    private UUID id;
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;
    @Column(nullable = false)
    private String category;
    @Column(name = "limit_minor", nullable = false)
    private long limitMinor;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Budget() {}

    public Budget(UUID id, UUID userId, String category, long limitMinor, String currency, Instant now) {
        this.id = id;
        this.userId = userId;
        this.category = category;
        this.currency = currency;
        this.createdAt = now;
        setLimitMinor(limitMinor);
    }

    public void setLimitMinor(long limitMinor) {
        if (limitMinor <= 0) throw new IllegalArgumentException("limit must be positive");
        this.limitMinor = limitMinor;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getCategory() { return category; }
    public long getLimitMinor() { return limitMinor; }
    public String getCurrency() { return currency; }
}
