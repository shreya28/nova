package app.nova.automations.infrastructure;

import app.nova.automations.application.AutomationEngine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Checks for daily automations that are due. Safe with several instances: due rows are claimed with SKIP LOCKED. */
@Component
@ConditionalOnProperty(name = "nova.automations.scheduler-enabled", havingValue = "true", matchIfMissing = true)
public class AutomationScheduler {

    private static final Logger log = LoggerFactory.getLogger(AutomationScheduler.class);
    private final AutomationEngine engine;
    private final NotificationStore notifications;
    private final java.time.Clock clock;

    public AutomationScheduler(AutomationEngine engine, NotificationStore notifications, java.time.Clock clock) {
        this.engine = engine;
        this.notifications = notifications;
        this.clock = clock;
    }

    /** Deletes stored briefings older than 30 days. */
    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT6H")
    public void purge() {
        try {
            notifications.purgeBriefingsBefore(java.time.LocalDate.now(clock).minusDays(30));
        } catch (RuntimeException e) {
            log.warn("Briefing purge failed: {}", e.getClass().getSimpleName());
        }
    }

    @Scheduled(initialDelayString = "${nova.automations.scheduler-initial-delay:PT20S}", fixedDelayString = "${nova.automations.scheduler-interval:PT30S}")
    public void tick() {
        try {
            int n = engine.runDue();
            if (n > 0) log.info("Ran {} scheduled automation(s)", n);
        } catch (RuntimeException e) {
            log.warn("Automation scheduler tick failed: {}", e.getClass().getSimpleName());
        }
    }
}
