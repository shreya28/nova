package app.nova.intelligence.infrastructure.ai;

import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;

final class Http {
    private Http() {}

    static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();

    /** Maps an HTTP error to a ProviderException without including the body (it may echo the prompt). */
    static ProviderException failure(String provider, HttpResponse<?> res) {
        int code = res.statusCode();
        if (code == 429) {
            Duration wait = res.headers().firstValue("retry-after").flatMap(Http::seconds).orElse(Duration.ofMinutes(5));
            return new ProviderException(provider + " rate limit reached", wait);
        }
        if (code == 401 || code == 403) return new ProviderException(provider + " rejected the API key (HTTP " + code + ")", Duration.ofHours(1));
        return new ProviderException(provider + " returned HTTP " + code, (Duration) null);
    }

    private static Optional<Duration> seconds(String v) {
        try {
            return Optional.of(Duration.ofSeconds(Math.clamp(Long.parseLong(v.trim()), 1, 3600)));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
