package com.meterflow.customer.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Request body for adding an existing platform user to a customer organization.
 */
public record AddMemberRequest(
        @NotBlank(message = "User email is required")
        @Email(message = "Email must be a valid email address")
        String email,

        @NotNull(message = "Role is required")
        OrganizationRole role
) {
}
