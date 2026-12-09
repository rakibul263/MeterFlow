package com.meterflow.identity.api;

/**
 * Access and refresh token pair emitted on registration, login, or token rotation.
 */
public record AuthTokenPair(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresInSeconds
) {
}
