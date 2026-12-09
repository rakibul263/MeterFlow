package com.meterflow.customer.api;

import jakarta.validation.constraints.NotNull;

/**
 * Request body for updating a member's organization role.
 */
public record ChangeMemberRoleRequest(
        @NotNull(message = "Role is required")
        OrganizationRole role
) {
}
