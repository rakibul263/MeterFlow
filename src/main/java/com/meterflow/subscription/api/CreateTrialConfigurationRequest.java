package com.meterflow.subscription.api;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Request registering default trial policy for a pricing plan version.
 */
public record CreateTrialConfigurationRequest(
        @NotNull(message = "pricingPlanVersionId is required")
        UUID pricingPlanVersionId,

        @Min(value = 1, message = "trialDays must be >= 1")
        int trialDays,

        Boolean autoConvertToPaid,
        Boolean usageIncludedDuringTrial
) {
    public boolean isAutoConvertToPaid() {
        return autoConvertToPaid == null || Boolean.TRUE.equals(autoConvertToPaid);
    }

    public boolean isUsageIncludedDuringTrial() {
        return usageIncludedDuringTrial == null || Boolean.TRUE.equals(usageIncludedDuringTrial);
    }
}
