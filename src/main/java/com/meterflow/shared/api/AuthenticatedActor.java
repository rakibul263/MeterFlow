package com.meterflow.shared.api;

import java.util.UUID;

/**
 * Authenticated user identity extracted from verified security credentials.
 */
public record AuthenticatedActor(
        UUID userId,
        String email,
        PlatformRole platformRole
) {

    public boolean isPlatformAdmin() {
        return platformRole == PlatformRole.PLATFORM_ADMIN;
    }
}
