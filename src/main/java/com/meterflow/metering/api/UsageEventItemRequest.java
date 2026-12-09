package com.meterflow.metering.api;

import com.fasterxml.jackson.annotation.JsonAlias;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * Individual raw usage event within a batch ingestion payload.
 * Validated per item to allow partial batch acceptance with itemized rejection diagnostics.
 */
public record UsageEventItemRequest(
        UUID customerId,
        String metricCode,
        BigDecimal quantity,
        @JsonAlias("eventTimestamp")
        String timestamp,
        String idempotencyKey,
        Map<String, Object> properties
) {
}

