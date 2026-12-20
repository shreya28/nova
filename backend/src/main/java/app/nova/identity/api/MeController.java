package app.nova.identity.api;

import app.nova.identity.api.AuthDtos.UpdateProfileRequest;
import app.nova.identity.api.AuthDtos.UserResponse;
import app.nova.identity.application.UserService;
import app.nova.shared.security.CurrentUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
@Tag(name = "Account")
public class MeController {

    private final UserService users;

    public MeController(UserService users) {
        this.users = users;
    }

    @GetMapping
    public UserResponse me() {
        return UserResponse.from(users.get(CurrentUser.id()));
    }

    @PatchMapping
    public UserResponse update(@Valid @RequestBody UpdateProfileRequest req) {
        return UserResponse.from(users.updateProfile(CurrentUser.id(), req.displayName(), req.timezone(), req.aiLocalOnly()));
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete() {
        users.deleteAccount(CurrentUser.id());
    }
}
