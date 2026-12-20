package app.nova.identity.application;

import app.nova.shared.security.SecurityProperties;
import app.nova.identity.domain.RefreshToken;
import app.nova.identity.domain.User;
import app.nova.identity.infrastructure.RefreshTokenRepository;
import app.nova.identity.infrastructure.UserRepository;
import app.nova.shared.Ids;
import app.nova.shared.error.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import app.nova.shared.events.EventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final String INVALID_CREDENTIALS = "Email or password is incorrect.";

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokens;
    private final LoginAttemptLimiter limiter;
    private final SecurityProperties props;
    private final Clock clock;
    private final EventPublisher events;
    /** Hash of a random password, compared against when the email is unknown, so timing doesn't reveal which emails exist. */
    private final String dummyHash;

    public AuthService(UserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder,
                       TokenService tokens, LoginAttemptLimiter limiter, SecurityProperties props, Clock clock, EventPublisher events) {
        this.events = events;
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.limiter = limiter;
        this.props = props;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public Session register(String email, String password, String displayName, String timezone) {
        String normalised = normaliseEmail(email);
        if (users.existsByEmail(normalised)) {
            throw ApiException.conflict("An account with this email already exists.");
        }
        Instant now = clock.instant();
        User user = new User(Ids.newId(clock), normalised, passwordEncoder.encode(password), displayName.trim(), validZone(timezone), now);
        users.save(user);
        events.publish(user.getId(), "user", user.getId(), "user.registered");
        log.info("User registered id={}", user.getId());
        return startSession(user, UUID.randomUUID(), now);
    }

    @Transactional
    public Session login(String email, String password) {
        String normalised = normaliseEmail(email);
        if (limiter.isBlocked(normalised)) {
            throw ApiException.tooManyRequests("Too many failed attempts. Try again in a few minutes.");
        }
        User user = users.findByEmail(normalised).orElse(null);
        boolean ok = passwordEncoder.matches(password, user != null ? user.getPasswordHash() : dummyHash);
        if (user == null || !ok || !user.isActive()) {
            limiter.recordFailure(normalised);
            throw ApiException.unauthorized(INVALID_CREDENTIALS);
        }
        limiter.reset(normalised);
        return startSession(user, UUID.randomUUID(), clock.instant());
    }

    static final Duration REUSE_GRACE = Duration.ofSeconds(10);

    /**
     * Rotates a refresh token. Presenting a token that was already rotated (outside a short grace window) means it was stolen or replayed:
     * the whole family is revoked and the user must sign in again.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public Session refresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw ApiException.unauthorized("Session expired. Sign in again.");
        }
        Instant now = clock.instant();
        RefreshToken current = refreshTokens.findByTokenHash(TokenService.sha256(rawRefreshToken))
                .orElseThrow(() -> ApiException.unauthorized("Session expired. Sign in again."));
        if (current.getRevokedAt() != null && current.getReplacedBy() != null) {
            // Grace window: two tabs (or a retried request) refreshing at the same moment present the same token.
            // A replay within a few seconds of rotation, while the replacement is still live, gets a sibling token
            // in the same family instead of logging the user out. Older replays are treated as theft.
            boolean concurrent = Duration.between(current.getRevokedAt(), now).compareTo(REUSE_GRACE) <= 0
                    && refreshTokens.findById(current.getReplacedBy()).map(r -> r.isUsable(now)).orElse(false);
            if (concurrent) {
                User user = users.findById(current.getUserId()).filter(User::isActive)
                        .orElseThrow(() -> ApiException.unauthorized("Session expired. Sign in again."));
                return startSession(user, current.getFamilyId(), now);
            }
            refreshTokens.revokeFamily(current.getFamilyId(), now);
            log.warn("Refresh token reuse detected; revoked family={} user={}", current.getFamilyId(), current.getUserId());
            throw ApiException.unauthorized("Session expired. Sign in again.");
        }
        if (!current.isUsable(now)) {
            throw ApiException.unauthorized("Session expired. Sign in again.");
        }
        User user = users.findById(current.getUserId()).filter(User::isActive)
                .orElseThrow(() -> ApiException.unauthorized("Session expired. Sign in again."));
        Session next = startSession(user, current.getFamilyId(), now);
        current.revoke(now, next.refreshTokenId());
        return next;
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) return;
        refreshTokens.findByTokenHash(TokenService.sha256(rawRefreshToken))
                .ifPresent(t -> refreshTokens.revokeFamily(t.getFamilyId(), clock.instant()));
    }

    private Session startSession(User user, UUID familyId, Instant now) {
        String raw = tokens.newOpaqueToken();
        RefreshToken rt = new RefreshToken(Ids.newId(clock), user.getId(), TokenService.sha256(raw), familyId, now.plus(props.refreshTokenTtl()), now);
        refreshTokens.save(rt);
        TokenService.IssuedAccessToken access = tokens.issueAccessToken(user);
        return new Session(user, access.value(), access.expiresAt(), raw, rt.getId());
    }

    static String normaliseEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    /** Legacy IANA names some browsers still report, mapped to their current names. */
    private static final java.util.Map<String, String> LEGACY_ZONES = java.util.Map.of(
            "Asia/Calcutta", "Asia/Kolkata",
            "Asia/Katmandu", "Asia/Kathmandu",
            "Asia/Rangoon", "Asia/Yangon",
            "Asia/Saigon", "Asia/Ho_Chi_Minh",
            "Asia/Dacca", "Asia/Dhaka",
            "Europe/Kiev", "Europe/Kyiv");

    static String validZone(String timezone) {
        if (timezone == null || timezone.isBlank()) return "Asia/Kolkata";
        try {
            String id = ZoneId.of(timezone.trim()).getId();
            return LEGACY_ZONES.getOrDefault(id, id);
        } catch (Exception e) {
            throw ApiException.badRequest("Unknown timezone: " + timezone);
        }
    }

    public record Session(User user, String accessToken, Instant accessTokenExpiresAt, String refreshToken, UUID refreshTokenId) {}
}
