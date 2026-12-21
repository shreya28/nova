package app.nova.activity.api;

import app.nova.activity.application.ActivityService;
import app.nova.activity.domain.ActivityEntry;
import app.nova.shared.error.ApiException;
import app.nova.shared.security.CurrentUser;
import app.nova.shared.web.PageResponse;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/activity")
public class ActivityController {

    private static final Set<String> AGGREGATES = Set.of("task", "calendar_event", "transaction", "bill", "budget", "subscription", "document", "user", "agent_run", "approval");

    private final ActivityService activity;

    public ActivityController(ActivityService activity) {
        this.activity = activity;
    }

    public record ActivityView(UUID id, String type, String aggregateType, UUID aggregateId, Instant occurredAt) {
        static ActivityView of(ActivityEntry e) {
            return new ActivityView(e.getId(), e.getEventType(), e.getAggregateType(), e.getAggregateId(), e.getOccurredAt());
        }
    }

    @GetMapping
    public PageResponse<ActivityView> list(@RequestParam(required = false) String aggregateType,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "50") int size) {
        if (aggregateType != null && !AGGREGATES.contains(aggregateType)) throw ApiException.badRequest("Unknown aggregateType: " + aggregateType);
        var result = activity.list(CurrentUser.id(), aggregateType, PageRequest.of(Math.max(0, page), Math.clamp(size, 1, 200)));
        return PageResponse.of(result, ActivityView::of);
    }
}
