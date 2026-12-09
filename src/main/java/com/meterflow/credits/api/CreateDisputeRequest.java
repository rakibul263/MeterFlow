package com.meterflow.credits.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreateDisputeRequest(
        UUID invoiceLineId,
        @NotNull(message = "category is required")
        DisputeCategory category,
        @NotBlank(message = "explanation is required")
        @Size(max = 1500, message = "explanation must not exceed 1500 characters")
        String explanation
) {
}
