package com.meterflow.payments.api;

import java.util.Map;

/**
 * Sanitized deterministic response returned by a {@link PaymentProvider}.
 */
public record ProviderChargeResult(
        PaymentProviderOutcome outcome,
        String providerReference,
        String responseCode,
        String sanitizedMessage,
        Map<String, Object> sanitizedMetadata,
        long durationMs
) {
}
