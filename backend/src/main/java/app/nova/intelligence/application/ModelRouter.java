package app.nova.intelligence.application;

import app.nova.intelligence.domain.DataClass;
import app.nova.intelligence.infrastructure.ai.AiConfig.CloudProviders;
import app.nova.intelligence.infrastructure.ai.AiProperties;
import app.nova.intelligence.infrastructure.ai.ChatMessage;
import app.nova.intelligence.infrastructure.ai.ChatProvider;
import app.nova.intelligence.infrastructure.ai.OllamaClient;
import app.nova.intelligence.infrastructure.ai.ProviderException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Picks who answers. GENERAL: free cloud providers in order, then the local model. PERSONAL (or the user chose
 * local-only): the local model only, never a cloud provider. Providers that fail are skipped for a while.
 */
@Service
public class ModelRouter {

    private static final Logger log = LoggerFactory.getLogger(ModelRouter.class);
    static final Duration FAILURE_COOLDOWN = Duration.ofSeconds(60);

    private final OllamaClient local;
    private final List<ChatProvider> cloud;
    private final AiProperties props;
    private final StringRedisTemplate redis;
    private final Clock clock;
    private final Map<String, Instant> skipUntil = new ConcurrentHashMap<>();

    public ModelRouter(OllamaClient local, CloudProviders cloud, AiProperties props, ObjectProvider<StringRedisTemplate> redis, Clock clock) {
        this.local = local;
        this.cloud = cloud.inOrder();
        this.props = props;
        this.redis = redis.getIfAvailable();
        this.clock = clock;
    }

    public record Answer(String text, ChatProvider provider) {}

    public static class AiUnavailableException extends RuntimeException {
        public AiUnavailableException(String message) { super(message); }
    }

    /** The providers that would be tried, in order. */
    public List<ChatProvider> chain(DataClass dataClass, boolean localOnly) {
        List<ChatProvider> chain = new ArrayList<>();
        if (dataClass == DataClass.GENERAL && !localOnly) {
            for (ChatProvider p : cloud) if (p.configured()) chain.add(p);
        }
        chain.add(local);
        return chain;
    }

    public Answer answer(DataClass dataClass, boolean localOnly, List<ChatMessage> messages, Consumer<String> onText) {
        List<String> skipped = new ArrayList<>();
        for (ChatProvider p : chain(dataClass, localOnly)) {
            // Defence in depth: whatever the chain says, personal data never leaves this machine.
            if (!p.isLocal() && (dataClass == DataClass.PERSONAL || localOnly)) throw new IllegalStateException("Refusing to send a personal request to " + p.id());
            if (coolingDown(p) || overDailyLimit(p)) {
                skipped.add(p.id());
                continue;
            }
            boolean[] started = {false};
            try {
                String text = p.chat(messages, t -> {
                    started[0] = true;
                    onText.accept(t);
                });
                skipUntil.remove(p.id());
                countCall(p);
                return new Answer(text, p);
            } catch (ProviderException e) {
                Duration wait = e.retryAfter() != null ? e.retryAfter() : FAILURE_COOLDOWN;
                skipUntil.put(p.id(), clock.instant().plus(wait));
                log.warn("AI provider {} failed ({}); skipping it for {}s", p.id(), e.getMessage(), wait.toSeconds());
                // Once part of an answer has been shown, switching provider would splice two answers together.
                if (started[0]) throw new AiUnavailableException("The answer was interrupted. Please try again.");
                skipped.add(p.id());
            }
        }
        log.warn("No AI provider available (tried or skipped: {})", skipped);
        throw new AiUnavailableException(dataClass == DataClass.PERSONAL || localOnly
                ? "The on-device model isn't running. Start Ollama and try again; personal questions are never sent to cloud AI."
                : "No AI model is available right now. Please try again in a minute.");
    }

    /** Forget provider failures (used by tests, and harmless otherwise). */
    public void resetCooldowns() {
        skipUntil.clear();
    }

    private boolean coolingDown(ChatProvider p) {
        Instant until = skipUntil.get(p.id());
        return until != null && clock.instant().isBefore(until);
    }

    private String counterKey(ChatProvider p) {
        return "nova:ai:calls:" + p.id() + ":" + LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    }

    private int dailyLimit(ChatProvider p) {
        var cfg = props.providers().get(p.id());
        return cfg == null ? 0 : cfg.dailyLimit();
    }

    /** Stops calling a free provider before its daily cap. Counts are best effort (Redis); without Redis there is no cap check. */
    private boolean overDailyLimit(ChatProvider p) {
        if (p.isLocal() || redis == null || dailyLimit(p) <= 0) return false;
        try {
            String v = redis.opsForValue().get(counterKey(p));
            return v != null && Long.parseLong(v) >= dailyLimit(p);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void countCall(ChatProvider p) {
        if (p.isLocal() || redis == null) return;
        try {
            String key = counterKey(p);
            redis.opsForValue().increment(key);
            redis.expire(key, Duration.ofDays(2));
        } catch (RuntimeException e) {
            // best effort
        }
    }
}
