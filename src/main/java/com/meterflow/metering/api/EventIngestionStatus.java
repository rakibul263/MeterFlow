package com.meterflow.metering.api;

/**
 * Per-event ingestion result status.
 */
public enum EventIngestionStatus {
    ACCEPTED,
    DUPLICATE,
    CONFLICT,
    REJECTED
}

