package com.meterflow.payments.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ResolveReviewPaymentRequest(
        @NotNull(message = "approveSuccess decision is required")
        Boolean approveSuccess,
        @Size(max = 120, message = "Provider reference must not exceed 120 characters")
        String providerReference,
        @NotBlank(message = "Resolution reason is required")
        @Size(max = 500, message = "Reason must not exceed 500 characters")
        String reason
) {
}
