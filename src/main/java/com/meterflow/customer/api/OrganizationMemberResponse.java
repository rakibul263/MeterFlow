package com.meterflow.customer.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Safe projection of an organization membership enriched with user profile summary.
 */
public record OrganizationMemberResponse(
        UUID id,
        UUID organizationId,
        UUID userId,
        String email,
        String displayName,
        OrganizationRole role,
        String status,
        Instant joinedAt
) {
}
