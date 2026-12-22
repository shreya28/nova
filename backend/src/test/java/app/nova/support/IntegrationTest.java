package app.nova.support;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

/** Full application on a random port against a real Postgres container. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "nova.security.refresh-cookie-secure=false",
        "nova.security.jwt-secret=integration-test-secret-0123456789abcdefghijklmnop",
        "nova.storage.documents-dir=${java.io.tmpdir}/nova-test-documents",
        "nova.automations.scheduler-enabled=false"
})
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
public abstract class IntegrationTest {

    /** Every AI provider points at the in-process fake; Groq and Gemini get dummy keys, OpenRouter none. */
    @org.springframework.test.context.DynamicPropertySource
    static void aiProviders(org.springframework.test.context.DynamicPropertyRegistry r) {
        FakeAiServer ai = FakeAiServer.get();
        r.add("nova.ai.local.base-url", () -> ai.url("ollama"));
        r.add("nova.ai.cloud-order", () -> "groq,gemini,openrouter");
        r.add("nova.ai.providers.groq.base-url", () -> ai.url("groq"));
        r.add("nova.ai.providers.groq.api-key", () -> "test-groq-key");
        r.add("nova.ai.providers.gemini.base-url", () -> ai.url("gemini"));
        r.add("nova.ai.providers.gemini.api-key", () -> "test-gemini-key");
        r.add("nova.ai.providers.openrouter.api-key", () -> "");
        r.add("nova.ml.url", () -> FakeMlServer.get().url());
        r.add("nova.ml.token", () -> FakeMlServer.TOKEN);
    }

    @Autowired
    private Environment env;

    protected ApiClient newClient() {
        return new ApiClient("http://localhost:" + env.getProperty("local.server.port"));
    }

    protected static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    /** Registers a fresh user and returns a client holding its access token and refresh cookie. */
    protected ApiClient registeredClient() {
        ApiClient c = newClient();
        var res = c.post("/api/v1/auth/register", """
                {"email":"%s","password":"correct-horse-battery","displayName":"Test User"}""".formatted(uniqueEmail()));
        if (res.status() != 201) throw new IllegalStateException("register failed: " + res.body());
        c.bearer(res.json().get("accessToken").asString());
        return c;
    }
}
