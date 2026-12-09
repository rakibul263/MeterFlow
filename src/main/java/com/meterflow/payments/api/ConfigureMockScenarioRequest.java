package com.meterflow.payments.api;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Platform-admin / test-only deterministic mock provider scenario configuration payload.
 */
public record ConfigureMockScenarioRequest(
        UUID invoiceId,
        UUID customerId,
        @Size(max = 120, message = "Payment method token must not exceed 120 characters")
        String paymentMethodToken,
        @Min(value = 1, message = "Attempt number must be >= 1")
        Integer attemptNumber,
        @NotNull(message = "Outcome is required")
        PaymentProviderOutcome outcome,
        @Size(max = 255, message = "Reason must not exceed 255 characters")
        String reason
) {
}
