package app.nova.intelligence.infrastructure.ai;

import java.time.Duration;

/** A provider could not answer. retryAfter is set for rate limits so the router can skip it for that long. */
public class ProviderException extends RuntimeException {
    private final Duration retryAfter;

    public ProviderException(String message, Duration retryAfter) {
        super(message);
        this.retryAfter = retryAfter;
    }

    public ProviderException(String message, Throwable cause) {
        super(message, cause);
        this.retryAfter = null;
    }

    public Duration retryAfter() { return retryAfter; }
}
