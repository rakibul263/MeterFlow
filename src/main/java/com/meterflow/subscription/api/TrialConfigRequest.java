package com.meterflow.subscription.api;

import jakarta.validation.constraints.Min;

/**
 * Trial configuration supplied inline when creating a subscription.
 */
public record TrialConfigRequest(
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
