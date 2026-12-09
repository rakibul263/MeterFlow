package com.meterflow.subscription.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Persisted plan-version trial configuration response.
 */
public record TrialConfigurationResponse(
        UUID id,
        UUID organizationId,
        UUID pricingPlanVersionId,
        int trialDays,
        boolean autoConvertToPaid,
        boolean usageIncludedDuringTrial,
        Instant createdAt,
        Instant updatedAt
) {
}
