package com.meterflow.metering.api;

/**
 * Overall batch outcome status returned by usage ingestion endpoints.
 */
public enum BatchIngestionStatus {
    ACCEPTED,
    PARTIALLY_ACCEPTED,
    REJECTED
}

