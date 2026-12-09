package com.meterflow.identity.api;

import jakarta.validation.constraints.NotBlank;

/**
 * Request body for refresh token rotation and logout revocation.
 */
public record RefreshTokenRequest(
        @NotBlank(message = "Refresh token is required")
        String refreshToken
) {
}
