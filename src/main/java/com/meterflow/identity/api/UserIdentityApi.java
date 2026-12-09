package com.meterflow.identity.api;

import java.util.Optional;
import java.util.UUID;

/**
 * Public facade exposed by {@code identity} for customer onboarding and membership lookup.
 */
public interface UserIdentityApi {

    UserSummary registerUser(RegisterUserCommand command);

    Optional<UserSummary> findByEmail(String rawEmail);

    Optional<UserSummary> findById(UUID userId);

    AuthTokenPair issueTokensForUser(UUID userId);

    void checkRegistrationRateLimit(String clientIp);
}
