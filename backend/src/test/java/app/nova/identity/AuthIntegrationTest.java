package app.nova.identity;

import static org.assertj.core.api.Assertions.assertThat;

import app.nova.support.ApiClient;
import app.nova.support.IntegrationTest;
import java.net.HttpCookie;
import org.junit.jupiter.api.Test;

class AuthIntegrationTest extends IntegrationTest {

    private static final String PASSWORD = "correct-horse-battery";

    private String register(ApiClient c, String email) {
        var res = c.post("/api/v1/auth/register", """
                {"email":"%s","password":"%s","displayName":"Aarav Mehta","timezone":"Asia/Kolkata"}""".formatted(email, PASSWORD));
        assertThat(res.status()).as(res.body()).isEqualTo(201);
        return res.json().get("accessToken").asString();
    }

    private HttpCookie refreshCookie(ApiClient c) {
        return c.cookies().getCookieStore().getCookies().stream().filter(k -> k.getName().equals("nova_refresh")).findFirst().orElse(null);
    }

    @Test
    void registerIssuesTokenAndHttpOnlyStrictCookie() {
        ApiClient c = newClient();
        String email = uniqueEmail();
        var res = c.post("/api/v1/auth/register", """
                {"email":"%s","password":"%s","displayName":"Aarav Mehta"}""".formatted(email.toUpperCase(), PASSWORD));
        assertThat(res.status()).isEqualTo(201);
        assertThat(res.json().get("user").get("email").asString()).isEqualTo(email);
        assertThat(res.json().get("user").has("passwordHash")).isFalse();
        String setCookie = res.header("Set-Cookie");
        assertThat(setCookie).contains("nova_refresh=").contains("HttpOnly").contains("SameSite=Strict").contains("Path=/api/v1/auth");
        assertThat(res.header("Cache-Control")).isEqualTo("no-store");

        var me = c.bearer(res.json().get("accessToken").asString()).get("/api/v1/me");
        assertThat(me.status()).isEqualTo(200);
        assertThat(me.json().get("displayName").asString()).isEqualTo("Aarav Mehta");
        assertThat(me.json().get("timezone").asString()).isEqualTo("Asia/Kolkata");
    }

    @Test
    void duplicateEmailIsRejectedCaseInsensitively() {
        String email = uniqueEmail();
        register(newClient(), email);
        var res = newClient().post("/api/v1/auth/register", """
                {"email":"%s","password":"%s","displayName":"Someone"}""".formatted(email.toUpperCase(), PASSWORD));
        assertThat(res.status()).isEqualTo(409);
        assertThat(res.header("Content-Type")).contains("application/problem+json");
        assertThat(res.json().get("type").asString()).endsWith("/conflict");
        assertThat(res.json().get("correlationId").asString()).isNotBlank();
    }

    @Test
    void validationErrorsListEachField() {
        var res = newClient().post("/api/v1/auth/register", """
                {"email":"not-an-email","password":"short","displayName":""}""");
        assertThat(res.status()).isEqualTo(400);
        assertThat(res.json().get("type").asString()).endsWith("/validation");
        assertThat(res.body()).contains("\"field\":\"email\"").contains("\"field\":\"password\"").contains("\"field\":\"displayName\"");
    }

    @Test
    void loginSucceedsWithCorrectPasswordAndFailsGenericallyOtherwise() {
        String email = uniqueEmail();
        register(newClient(), email);

        var ok = newClient().post("/api/v1/auth/login", """
                {"email":"%s","password":"%s"}""".formatted(email, PASSWORD));
        assertThat(ok.status()).isEqualTo(200);

        var wrongPassword = newClient().post("/api/v1/auth/login", """
                {"email":"%s","password":"wrong-password-123"}""".formatted(email));
        var unknownUser = newClient().post("/api/v1/auth/login", """
                {"email":"%s","password":"wrong-password-123"}""".formatted(uniqueEmail()));
        assertThat(wrongPassword.status()).isEqualTo(401);
        assertThat(unknownUser.status()).isEqualTo(401);
        // Same message: the response must not reveal whether the account exists.
        assertThat(wrongPassword.json().get("detail")).isEqualTo(unknownUser.json().get("detail"));
    }

    @Test
    void repeatedFailuresAreRateLimited() {
        String email = uniqueEmail();
        register(newClient(), email);
        String bad = """
                {"email":"%s","password":"wrong-password-123"}""".formatted(email);
        for (int i = 0; i < 5; i++) assertThat(newClient().post("/api/v1/auth/login", bad).status()).isEqualTo(401);
        assertThat(newClient().post("/api/v1/auth/login", bad).status()).isEqualTo(429);
        // Even the correct password is refused while blocked.
        assertThat(newClient().post("/api/v1/auth/login", """
                {"email":"%s","password":"%s"}""".formatted(email, PASSWORD)).status()).isEqualTo(429);
    }

    @Test
    void protectedEndpointsRequireAValidToken() {
        var anon = newClient().get("/api/v1/me");
        assertThat(anon.status()).isEqualTo(401);
        assertThat(anon.header("Content-Type")).contains("application/problem+json");

        String token = register(newClient(), uniqueEmail());
        String tampered = token.substring(0, token.length() - 4) + (token.endsWith("AAAA") ? "BBBB" : "AAAA");
        assertThat(newClient().bearer(tampered).get("/api/v1/me").status()).isEqualTo(401);
        assertThat(newClient().bearer("not.a.jwt").get("/api/v1/me").status()).isEqualTo(401);
    }

    @Test
    void refreshRotatesTokenAndDetectsReuse() {
        ApiClient c = newClient();
        register(c, uniqueEmail());
        HttpCookie original = refreshCookie(c);
        assertThat(original).isNotNull();

        var first = c.post("/api/v1/auth/refresh", null);
        assertThat(first.status()).isEqualTo(200);
        HttpCookie rotated = refreshCookie(c);
        assertThat(rotated.getValue()).isNotEqualTo(original.getValue());


        // The legitimate client keeps using the app and rotates again, so the original's direct replacement is spent.
        assertThat(c.post("/api/v1/auth/refresh", null).status()).isEqualTo(200);
        rotated = refreshCookie(c);

        // An attacker replays the stolen original token. Outside the concurrent-refresh grace case, this is theft.
        ApiClient attacker = newClient();
        attacker.cookies().getCookieStore().add(java.net.URI.create("http://localhost"), original);
        var replay = attacker.send("POST", "/api/v1/auth/refresh", null,
                java.util.Map.of("Cookie", "nova_refresh=" + original.getValue()));
        assertThat(replay.status()).isEqualTo(401);

        // Reuse revoked the whole family, so the legitimate rotated token is dead too.
        var afterReuse = newClient().send("POST", "/api/v1/auth/refresh", null,
                java.util.Map.of("Cookie", "nova_refresh=" + rotated.getValue()));
        assertThat(afterReuse.status()).isEqualTo(401);
    }

    @Test
    void concurrentRefreshWithinGraceWindowDoesNotLogOut() {
        ApiClient c = newClient();
        register(c, uniqueEmail());
        String original = refreshCookie(c).getValue();
        assertThat(c.post("/api/v1/auth/refresh", null).status()).isEqualTo(200);
        // A second tab presents the same (just-rotated) token a moment later.
        ApiClient otherTab = newClient();
        var replay = otherTab.send("POST", "/api/v1/auth/refresh", null, java.util.Map.of("Cookie", "nova_refresh=" + original));
        assertThat(replay.status()).as(replay.body()).isEqualTo(200);
        // The first tab's session is still valid.
        assertThat(c.post("/api/v1/auth/refresh", null).status()).isEqualTo(200);
    }

    @Test
    void refreshWithoutCookieFails() {
        assertThat(newClient().post("/api/v1/auth/refresh", null).status()).isEqualTo(401);
    }

    @Test
    void logoutRevokesTheRefreshToken() {
        ApiClient c = newClient();
        register(c, uniqueEmail());
        String raw = refreshCookie(c).getValue();
        assertThat(c.post("/api/v1/auth/logout", null).status()).isEqualTo(204);
        var res = newClient().send("POST", "/api/v1/auth/refresh", null, java.util.Map.of("Cookie", "nova_refresh=" + raw));
        assertThat(res.status()).isEqualTo(401);
    }

    @Test
    void profileUpdateAndValidation() {
        ApiClient c = registeredClient();
        var ok = c.patch("/api/v1/me", """
                {"displayName":"  Priya  ","timezone":"Europe/London"}""");
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.json().get("displayName").asString()).isEqualTo("Priya");
        assertThat(ok.json().get("timezone").asString()).isEqualTo("Europe/London");

        var legacy = c.patch("/api/v1/me", """
                {"timezone":"Asia/Calcutta"}""");
        assertThat(legacy.json().get("timezone").asString()).isEqualTo("Asia/Kolkata");

        var bad = c.patch("/api/v1/me", """
                {"timezone":"Mars/Olympus"}""");
        assertThat(bad.status()).isEqualTo(400);
    }

    @Test
    void deletingAccountRemovesAccess() {
        ApiClient c = newClient();
        String email = uniqueEmail();
        c.bearer(register(c, email));
        assertThat(c.delete("/api/v1/me").status()).isEqualTo(204);
        assertThat(newClient().post("/api/v1/auth/login", """
                {"email":"%s","password":"%s"}""".formatted(email, PASSWORD)).status()).isEqualTo(401);
        assertThat(c.get("/api/v1/me").status()).isEqualTo(404);
    }

    @Test
    void securityHeadersAndPublicHealth() {
        var health = newClient().get("/actuator/health");
        assertThat(health.status()).isEqualTo(200);
        assertThat(health.header("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(health.header("X-Correlation-Id")).isNotBlank();
        assertThat(newClient().get("/actuator/env").status()).isEqualTo(401);
        // Metrics need sign-in on the API port. (In production they are served without a token only on the internal
        // management port 8081; Spring Boot turns metric exporters off in tests, so that part is checked on the live stack.)
        assertThat(newClient().get("/actuator/prometheus").status()).isEqualTo(401);
    }
}
