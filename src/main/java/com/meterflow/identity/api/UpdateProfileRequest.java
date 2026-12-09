package com.meterflow.identity.api;

import jakarta.validation.constraints.Size;

/**
 * Request body for updating non-privileged user profile attributes.
 */
public record UpdateProfileRequest(
        @Size(min = 1, max = 100, message = "First name must be between 1 and 100 characters")
        String firstName,

        @Size(min = 1, max = 100, message = "Last name must be between 1 and 100 characters")
        String lastName,

        @Size(min = 1, max = 200, message = "Display name must be between 1 and 200 characters")
        String displayName
) {
}
