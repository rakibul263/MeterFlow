package com.meterflow.customer.api;

import com.meterflow.customer.domain.OrganizationStatus;
import jakarta.validation.constraints.NotNull;

/**
 * Platform administrator governance request for updating an organization's lifecycle state.
 */
public record UpdateOrganizationStatusRequest(
        @NotNull(message = "Status is required")
        OrganizationStatus status
) {
}
