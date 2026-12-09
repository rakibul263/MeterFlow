package com.meterflow.invoicing.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Request initiating a partitioned Spring Batch billing run for eligible subscription periods.
 */
public record CreateBillingRunRequest(
        Instant cutoffTimestamp,
        Instant billingPeriodStart,
        Instant billingPeriodEnd,
        UUID customerId,
        UUID subscriptionId,
        Boolean autoFinalize
) {
    public boolean isAutoFinalize() {
        return Boolean.TRUE.equals(autoFinalize);
    }
}
