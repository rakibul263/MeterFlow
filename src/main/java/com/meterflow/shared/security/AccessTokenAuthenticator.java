package com.meterflow.shared.security;

import com.meterflow.shared.api.AuthenticatedActor;

import java.util.Optional;

/**
 * Contract implemented by the identity module to authenticate incoming bearer access tokens
 * without introducing a compile-time dependency from {@code shared} to {@code identity}.
 */
public interface AccessTokenAuthenticator {

    Optional<AuthenticatedActor> authenticateBearerToken(String rawToken);
}
