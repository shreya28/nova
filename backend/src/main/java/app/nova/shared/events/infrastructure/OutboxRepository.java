package app.nova.shared.events.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {

    /** Oldest unpublished events, locked so that several app instances never relay the same rows. */
    @Query(value = "select * from outbox_event where published_at is null order by id limit :limit for update skip locked", nativeQuery = true)
    List<OutboxEvent> lockNextBatch(@Param("limit") int limit);

    @Query("select count(e) from OutboxEvent e where e.publishedAt is null")
    long countUnpublished();

    @Modifying
    @Query("delete from OutboxEvent e where e.publishedAt is not null and e.publishedAt < :before")
    int deletePublishedBefore(@Param("before") Instant before);
}
