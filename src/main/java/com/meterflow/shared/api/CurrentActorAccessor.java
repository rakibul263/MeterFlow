package com.meterflow.shared.api;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Safe accessor for the current authenticated user principal.
 */
@Component
public class CurrentActorAccessor {

    public Optional<AuthenticatedActor> getOptionalActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return Optional.empty();
        }
        Object principal = auth.getPrincipal();
        if (principal instanceof AuthenticatedActor actor) {
            return Optional.of(actor);
        }
        return Optional.empty();
    }

    public AuthenticatedActor getRequiredActor() {
        return getOptionalActor()
                .orElseThrow(() -> new AuthenticationCredentialsNotFoundException(
                        "Authenticated MeterFlow actor is required"));
    }
}
