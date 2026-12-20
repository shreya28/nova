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
        "nova.storage.documents-dir=${java.io.tmpdir}/nova-test-documents"
})
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
public abstract class IntegrationTest {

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
