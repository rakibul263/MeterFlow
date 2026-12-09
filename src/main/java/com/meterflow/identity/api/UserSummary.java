package com.meterflow.identity.api;

import com.meterflow.shared.api.PlatformRole;

import java.time.Instant;
import java.util.UUID;

/**
 * Public read projection of a platform user identity (never exposes password hashes or tokens).
 */
public record UserSummary(
        UUID id,
        String email,
        String firstName,
        String lastName,
        String displayName,
        PlatformRole platformRole,
        boolean emailVerified,
        Instant createdAt
) {
}
