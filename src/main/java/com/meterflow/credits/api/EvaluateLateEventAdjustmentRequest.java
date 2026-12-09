package com.meterflow.credits.api;

import java.util.UUID;

public record EvaluateLateEventAdjustmentRequest(
        UUID invoiceId,
        UUID subscriptionPeriodId
) {
}
