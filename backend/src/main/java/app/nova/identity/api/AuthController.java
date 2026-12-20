package app.nova.identity.api;

import app.nova.identity.api.AuthDtos.LoginRequest;
import app.nova.identity.api.AuthDtos.RegisterRequest;
import app.nova.identity.api.AuthDtos.SessionResponse;
import app.nova.identity.api.AuthDtos.UserResponse;
import app.nova.identity.application.AuthService;
import app.nova.shared.security.SecurityProperties;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Access token returned in the body (kept in memory by the SPA); refresh token only in an
 * HttpOnly, SameSite=Strict cookie scoped to /api/v1/auth, so scripts can never read it.
 */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Auth")
public class AuthController {

    public static final String REFRESH_COOKIE = "nova_refresh";
    private static final String COOKIE_PATH = "/api/v1/auth";

    private final AuthService auth;
    private final SecurityProperties props;

    public AuthController(AuthService auth, SecurityProperties props) {
        this.auth = auth;
        this.props = props;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public SessionResponse register(@Valid @RequestBody RegisterRequest req, HttpServletResponse response) {
        return toResponse(auth.register(req.email(), req.password(), req.displayName(), req.timezone()), response);
    }

    @PostMapping("/login")
    public SessionResponse login(@Valid @RequestBody LoginRequest req, HttpServletResponse response) {
        return toResponse(auth.login(req.email(), req.password()), response);
    }

    @PostMapping("/refresh")
    public SessionResponse refresh(@CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken, HttpServletResponse response) {
        try {
            return toResponse(auth.refresh(refreshToken), response);
        } catch (RuntimeException e) {
            clearCookie(response);
            throw e;
        }
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken, HttpServletResponse response) {
        auth.logout(refreshToken);
        clearCookie(response);
    }

    private SessionResponse toResponse(AuthService.Session s, HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(s.refreshToken(), props.refreshTokenTtl()).toString());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return new SessionResponse(s.accessToken(), s.accessTokenExpiresAt(), UserResponse.from(s.user()));
    }

    private void clearCookie(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)
                .secure(props.refreshCookieSecure())
                .sameSite("Strict")
                .path(COOKIE_PATH)
                .maxAge(maxAge)
                .build();
    }
}
