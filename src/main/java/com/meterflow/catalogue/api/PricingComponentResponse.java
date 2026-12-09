package com.meterflow.catalogue.api;

import java.util.List;
import java.util.UUID;

/**
 * Detailed representation of one configured charge component inside a plan version.
 */
public record PricingComponentResponse(
        UUID id,
        int sortOrder,
        String displayName,
        String description,
        String chargeType,
        UUID metricId,
        String metricCode,
        boolean proratable,
        boolean taxable,
        ChargeConfigurationSpec configuration,
        List<TierSpec> tiers,
        FreeAllowanceSpec freeAllowance,
        MinimumCommitmentSpec minimumCommitment
) {
}
