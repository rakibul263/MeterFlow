package com.meterflow.metering.api;

import java.util.List;
import java.util.UUID;

/**
 * Structured batch ingestion summary reporting aggregate counts and ordered per-event results.
 */
public record BatchIngestionResponse(
        UUID batchId,
        int received,
        int accepted,
        int duplicates,
        int conflicts,
        int rejected,
        BatchIngestionStatus status,
        List<BatchIngestionResultItem> results
) {
}

