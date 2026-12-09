package com.meterflow.credits.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResolveDisputeRequest(
        @NotBlank(message = "resolutionOutcome is required")
        @Size(max = 1000, message = "resolutionOutcome must not exceed 1000 characters")
        String resolutionOutcome
) {
}
