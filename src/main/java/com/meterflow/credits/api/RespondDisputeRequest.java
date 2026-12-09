package com.meterflow.credits.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RespondDisputeRequest(
        @NotBlank(message = "message is required")
        @Size(max = 1500, message = "message must not exceed 1500 characters")
        String message
) {
}
