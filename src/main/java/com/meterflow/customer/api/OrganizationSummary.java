package com.meterflow.customer.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Public customer organization projection exposed by {@code customer}.
 */
public record OrganizationSummary(
        UUID id,
        String name,
        String legalName,
        String slug,
        String status,
        String contactEmail,
        String contactPhone,
        String countryCode,
        String timezone,
        OrganizationRole currentUserRole,
        Instant createdAt
) {
}
