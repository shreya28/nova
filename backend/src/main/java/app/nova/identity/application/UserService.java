package app.nova.identity.application;

import app.nova.identity.domain.User;
import app.nova.identity.infrastructure.RefreshTokenRepository;
import app.nova.identity.infrastructure.UserRepository;
import app.nova.shared.error.ApiException;
import java.time.Clock;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final Clock clock;

    public UserService(UserRepository users, RefreshTokenRepository refreshTokens, Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public User get(UUID userId) {
        return users.findById(userId).orElseThrow(() -> ApiException.notFound("Account"));
    }

    /** The user's timezone, for modules that need local-time logic (recurrence, availability, date parsing). */
    @Transactional(readOnly = true)
    public java.time.ZoneId zoneOf(UUID userId) {
        return users.findById(userId).map(u -> java.time.ZoneId.of(u.getTimezone())).orElse(java.time.ZoneOffset.UTC);
    }

    @Transactional
    public User updateProfile(UUID userId, String displayName, String timezone) {
        User user = get(userId);
        user.updateProfile(displayName == null ? null : displayName.trim(), timezone == null ? null : AuthService.validZone(timezone), clock.instant());
        return user;
    }

    /** Permanently deletes the account; all user-owned rows cascade via foreign keys. */
    @Transactional
    public void deleteAccount(UUID userId) {
        refreshTokens.revokeAllForUser(userId, clock.instant());
        users.deleteById(userId);
        log.info("User deleted id={}", userId);
    }
}
