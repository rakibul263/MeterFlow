package com.meterflow.invoicing.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.time.Instant;

/**
 * Optional request parameters when explicitly finalizing a DRAFT invoice.
 */
public record FinalizeInvoiceRequest(
        Instant issueDate,
        @Min(value = 0, message = "dueDays must be >= 0")
        @Max(value = 365, message = "dueDays must not exceed 365")
        Integer dueDays,
        @Size(max = 500, message = "reason must not exceed 500 characters")
        String reason
) {
}
