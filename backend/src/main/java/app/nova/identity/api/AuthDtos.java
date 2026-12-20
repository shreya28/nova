package app.nova.identity.api;

import app.nova.identity.domain.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public final class AuthDtos {

    private AuthDtos() {}

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 10, max = 128, message = "must be 10 to 128 characters") String password,
            @NotBlank @Size(max = 80) String displayName,
            @Size(max = 64) String timezone) {}

    public record LoginRequest(@NotBlank @Email String email, @NotBlank @Size(max = 128) String password) {}

    public record UpdateProfileRequest(@Size(min = 1, max = 80) String displayName, @Size(max = 64) String timezone, Boolean aiLocalOnly) {}

    public record UserResponse(UUID id, String email, String displayName, String timezone, String locale, boolean aiLocalOnly, Instant createdAt) {
        public static UserResponse from(User u) {
            return new UserResponse(u.getId(), u.getEmail(), u.getDisplayName(), u.getTimezone(), u.getLocale(), u.isAiLocalOnly(), u.getCreatedAt());
        }
    }

    public record SessionResponse(String accessToken, Instant accessTokenExpiresAt, UserResponse user) {}
}
