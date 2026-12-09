package com.meterflow.identity.api;

import com.meterflow.shared.api.PlatformRole;

import java.time.Instant;
import java.util.UUID;

/**
 * Safe current-user profile DTO excluding credentials.
 */
public record UserProfileResponse(
        UUID id,
        String email,
        String firstName,
        String lastName,
        String displayName,
        PlatformRole platformRole,
        boolean emailVerified,
        Instant lastLoginAt,
        Instant createdAt,
        Instant updatedAt
) {
}
