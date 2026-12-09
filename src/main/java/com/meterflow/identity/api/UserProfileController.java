package com.meterflow.identity.api;

import com.meterflow.identity.application.UserAccountService;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Self-service authenticated user profile management endpoints.
 */
@RestController
@RequestMapping("/api/v1/users/me")
@Tag(name = "User Profile", description = "Authenticated self-service profile and password management")
@SecurityRequirement(name = "BearerAuth")
public class UserProfileController {

    private final UserAccountService userAccountService;
    private final CurrentActorAccessor currentActorAccessor;

    public UserProfileController(
            UserAccountService userAccountService,
            CurrentActorAccessor currentActorAccessor
    ) {
        this.userAccountService = userAccountService;
        this.currentActorAccessor = currentActorAccessor;
    }

    @GetMapping
    @Operation(summary = "Get current authenticated user's profile")
    public ResponseEntity<UserProfileResponse> getProfile() {
        AuthenticatedActor actor = currentActorAccessor.getRequiredActor();
        return ResponseEntity.ok(userAccountService.getCurrentProfile(actor.userId()));
    }

    @PatchMapping
    @Operation(summary = "Update current authenticated user's permitted profile fields")
    public ResponseEntity<UserProfileResponse> updateProfile(@Valid @RequestBody UpdateProfileRequest request) {
        AuthenticatedActor actor = currentActorAccessor.getRequiredActor();
        return ResponseEntity.ok(userAccountService.updateProfile(actor.userId(), request));
    }

    @PatchMapping("/password")
    @Operation(summary = "Rotate password and revoke all active refresh tokens")
    public ResponseEntity<Void> changePassword(
            @Valid @RequestBody ChangePasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        AuthenticatedActor actor = currentActorAccessor.getRequiredActor();
        userAccountService.changePassword(actor.userId(), request, httpRequest.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }
}
