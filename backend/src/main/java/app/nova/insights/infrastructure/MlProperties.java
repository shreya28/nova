package app.nova.insights.infrastructure;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Connection to the ML service. With no token the service is treated as switched off and NOVA uses
 * clearly labelled rules instead; there is deliberately no built-in default token.
 */
@ConfigurationProperties("nova.ml")
public record MlProperties(String url, String token, Duration timeout) {
    public MlProperties {
        if (url == null || url.isBlank()) url = "http://127.0.0.1:8090";
        if (timeout == null) timeout = Duration.ofSeconds(15);
    }

    public boolean enabled() {
        return token != null && token.length() >= 32;
    }
}
