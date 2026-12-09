package com.meterflow.metering.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Batch usage ingestion request accepting between 1 and 1,000 raw usage events.
 */
public record BatchUsageIngestionRequest(
        @NotNull(message = "events list is required")
        @Size(min = 1, max = 1000, message = "Batch size must be between 1 and 1000 events")
        List<UsageEventItemRequest> events
) {
}

