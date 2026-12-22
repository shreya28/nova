package app.nova.automations.api;

import app.nova.automations.application.BriefingService;
import app.nova.automations.application.NotificationService;
import app.nova.shared.security.CurrentUser;
import java.time.LocalTime;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class NotificationController {

    private final NotificationService notifications;
    private final BriefingService briefings;

    public NotificationController(NotificationService notifications, BriefingService briefings) {
        this.notifications = notifications;
        this.briefings = briefings;
    }

    public record SettingsRequest(LocalTime quietStart, LocalTime quietEnd) {}

    @GetMapping("/notifications")
    public NotificationService.Inbox inbox() {
        return notifications.inbox(CurrentUser.id());
    }

    @PostMapping("/notifications/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@PathVariable UUID id) {
        notifications.markRead(CurrentUser.id(), id);
    }

    @PostMapping("/notifications/read-all")
    public Map<String, Integer> readAll() {
        return Map.of("marked", notifications.markAllRead(CurrentUser.id()));
    }

    @GetMapping("/notifications/settings")
    public NotificationService.Settings settings() {
        return notifications.settings(CurrentUser.id());
    }

    @PutMapping("/notifications/settings")
    public NotificationService.Settings saveSettings(@RequestBody SettingsRequest r) {
        return notifications.saveSettings(CurrentUser.id(), r.quietStart(), r.quietEnd());
    }

    @GetMapping("/briefings/today")
    public BriefingService.Briefing today(@RequestParam(defaultValue = "false") boolean refresh) {
        return briefings.today(CurrentUser.id(), refresh);
    }
}
