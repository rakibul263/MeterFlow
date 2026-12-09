package com.meterflow.catalogue.domain;

import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.FreeAllowanceSpec;
import com.meterflow.catalogue.api.MinimumCommitmentSpec;
import com.meterflow.catalogue.api.TierSpec;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable domain model representing a single billable or fixed component inside a plan version.
 */
public record PricingComponentModel(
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
    public PricingComponentModel {
        Objects.requireNonNull(id, "component id is required");
        Objects.requireNonNull(displayName, "displayName is required");
        Objects.requireNonNull(chargeType, "chargeType is required");
        Objects.requireNonNull(configuration, "configuration is required");
        tiers = tiers == null ? List.of() : List.copyOf(tiers);
    }
}
