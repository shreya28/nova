package app.nova.finance.infrastructure;

import app.nova.finance.domain.Bill;
import app.nova.finance.domain.Budget;
import app.nova.finance.domain.FinanceTransaction;
import app.nova.finance.domain.Subscription;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {
    List<Subscription> findByUserIdOrderByNextChargeOn(UUID userId);
    Optional<Subscription> findByIdAndUserId(UUID id, UUID userId);
}
