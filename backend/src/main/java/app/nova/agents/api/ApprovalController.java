package app.nova.agents.api;

import app.nova.agents.application.AgentViews.ApprovalView;
import app.nova.agents.application.ApprovalService;
import app.nova.agents.domain.AgentTypes.ApprovalStatus;
import app.nova.shared.error.ApiException;
import app.nova.shared.security.CurrentUser;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/approvals")
public class ApprovalController {

    private final ApprovalService approvals;

    public ApprovalController(ApprovalService approvals) {
        this.approvals = approvals;
    }

    @GetMapping
    public List<ApprovalView> list(@RequestParam(required = false) String status) {
        ApprovalStatus s = null;
        if (status != null && !status.isBlank()) {
            try {
                s = ApprovalStatus.valueOf(status.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("Unknown status.");
            }
        }
        return approvals.list(CurrentUser.id(), s);
    }

    @GetMapping("/count")
    public Map<String, Integer> count() {
        return Map.of("pending", approvals.pendingCount(CurrentUser.id()));
    }

    @PostMapping("/{id}/approve")
    public ApprovalView approve(@PathVariable UUID id) {
        return approvals.approve(CurrentUser.id(), id);
    }

    @PostMapping("/{id}/reject")
    public ApprovalView reject(@PathVariable UUID id) {
        return approvals.reject(CurrentUser.id(), id);
    }
}
