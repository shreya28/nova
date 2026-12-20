package app.nova.activity.infrastructure;

import app.nova.activity.domain.ActivityEntry;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ActivityRepository extends JpaRepository<ActivityEntry, UUID> {

    Page<ActivityEntry> findByUserIdOrderByOccurredAtDesc(UUID userId, Pageable pageable);

    Page<ActivityEntry> findByUserIdAndAggregateTypeOrderByOccurredAtDesc(UUID userId, String aggregateType, Pageable pageable);

    /**
     * Idempotent insert: a redelivered event (same id) is ignored, and an event for an account that no longer exists
     * is skipped instead of failing on the foreign key.
     */
    @Modifying
    @Query(value = """
            insert into activity_entry (id, user_id, event_type, aggregate_type, aggregate_id, occurred_at, recorded_at)
            select :id, :userId, :eventType, :aggregateType, :aggregateId, :occurredAt, :recordedAt
            where exists (select 1 from app_user u where u.id = :userId)
            on conflict (id) do nothing""", nativeQuery = true)
    int insertIfNew(@Param("id") UUID id, @Param("userId") UUID userId, @Param("eventType") String eventType,
                    @Param("aggregateType") String aggregateType, @Param("aggregateId") UUID aggregateId,
                    @Param("occurredAt") Instant occurredAt, @Param("recordedAt") Instant recordedAt);
}
