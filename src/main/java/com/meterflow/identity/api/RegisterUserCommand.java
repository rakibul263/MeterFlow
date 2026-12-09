package com.meterflow.identity.api;

/**
 * Command payload for registering a new user identity. Platform role is strictly controlled server-side.
 */
public record RegisterUserCommand(
        String firstName,
        String lastName,
        String email,
        String rawPassword,
        String clientIp
) {
}
