package com.meterflow.payments.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record WriteOffDunningRequest(
        @NotBlank(message = "Write-off reason is required")
        @Size(max = 500, message = "Reason must not exceed 500 characters")
        String reason
) {
}
