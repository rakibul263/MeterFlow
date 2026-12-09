package com.meterflow.credits.api;

import jakarta.validation.constraints.Size;

public record DecisionCorrectionRequest(
        @Size(max = 500, message = "notes must not exceed 500 characters")
        String notes
) {
}
