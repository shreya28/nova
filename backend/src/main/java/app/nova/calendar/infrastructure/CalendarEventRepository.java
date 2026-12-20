package app.nova.calendar.infrastructure;

import app.nova.calendar.domain.CalendarEvent;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CalendarEventRepository extends JpaRepository<CalendarEvent, UUID> {

    Optional<CalendarEvent> findByIdAndUserId(UUID id, UUID userId);

    /** Events overlapping [from, to). */
    @Query("select e from CalendarEvent e where e.userId = :userId and e.startsAt < :to and e.endsAt > :from order by e.startsAt")
    List<CalendarEvent> findOverlapping(UUID userId, Instant from, Instant to);
}
