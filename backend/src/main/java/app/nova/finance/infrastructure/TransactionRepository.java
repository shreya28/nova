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

public interface TransactionRepository extends JpaRepository<FinanceTransaction, UUID> {

    Optional<FinanceTransaction> findByIdAndUserId(UUID id, UUID userId);

    @Query("""
            select t from FinanceTransaction t where t.userId = :userId
            and t.occurredOn >= :from and t.occurredOn <= :to
            and (:category is null or t.category = :category)
            order by t.occurredOn desc, t.createdAt desc""")
    Page<FinanceTransaction> search(UUID userId, LocalDate from, LocalDate to, String category, Pageable pageable);

    @Query("select t from FinanceTransaction t where t.userId = :userId and t.occurredOn >= :from and t.occurredOn <= :to")
    List<FinanceTransaction> inRange(UUID userId, LocalDate from, LocalDate to);

    boolean existsByUserIdAndSourceRef(UUID userId, String sourceRef);
}
