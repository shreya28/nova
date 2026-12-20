package app.nova.activity.application;

import app.nova.activity.domain.ActivityEntry;
import app.nova.activity.infrastructure.ActivityRepository;
import app.nova.shared.events.EventEnvelope;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ActivityService {

    /** Events that are not meaningful in a personal activity history. */
    private static final Set<String> IGNORED = Set.of("user.account_deleted");

    private final ActivityRepository activity;
    private final Clock clock;

    public ActivityService(ActivityRepository activity, Clock clock) {
        this.activity = activity;
        this.clock = clock;
    }

    /** Returns true if a new entry was recorded. */
    @Transactional
    public boolean record(EventEnvelope e) {
        if (e.userId() == null || e.type() == null || IGNORED.contains(e.type())) return false;
        return activity.insertIfNew(e.id(), e.userId(), e.type(), e.aggregateType(), e.aggregateId(), e.occurredAt(), clock.instant()) == 1;
    }

    @Transactional(readOnly = true)
    public Page<ActivityEntry> list(UUID userId, String aggregateType, Pageable pageable) {
        return aggregateType == null
                ? activity.findByUserIdOrderByOccurredAtDesc(userId, pageable)
                : activity.findByUserIdAndAggregateTypeOrderByOccurredAtDesc(userId, aggregateType, pageable);
    }
}
