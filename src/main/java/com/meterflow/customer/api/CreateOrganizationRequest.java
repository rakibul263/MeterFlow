package com.meterflow.customer.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request body for creating a new customer organization for the authenticated user.
 */
public record CreateOrganizationRequest(
        @NotBlank(message = "Organization name is required")
        @Size(min = 2, max = 150, message = "Organization name must be between 2 and 150 characters")
        String name,

        @Size(max = 200, message = "Legal name must not exceed 200 characters")
        String legalName,

        @Pattern(regexp = "^[a-z0-9]+(?:-[a-z0-9]+)*$", message = "Slug must be lowercase alphanumeric with hyphens")
        @Size(max = 120, message = "Slug must not exceed 120 characters")
        String slug,

        @Email(message = "Contact email must be a valid email address")
        String contactEmail,

        @Size(max = 40, message = "Contact phone must not exceed 40 characters")
        String contactPhone,

        @Pattern(regexp = "^[A-Za-z]{2}$", message = "Country code must be ISO 3166-1 alpha-2")
        String countryCode,

        @Size(max = 64, message = "Timezone must not exceed 64 characters")
        String timezone
) {
}
