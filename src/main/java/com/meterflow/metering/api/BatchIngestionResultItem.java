package com.meterflow.metering.api;

import java.util.UUID;

/**
 * Per-event outcome within a usage batch ingestion response.
 */
public record BatchIngestionResultItem(
        int index,
        String idempotencyKey,
        EventIngestionStatus status,
        UUID eventId,
        LateArrivalStatus lateArrivalStatus,
        ProcessingStatus processingStatus,
        String errorCode,
        String message
) {
}

