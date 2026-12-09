package com.meterflow.metering.api;

/**
 * Cause for creating or incrementing an aggregation result revision.
 */
public enum AggregationRevisionReason {
    INITIAL_INGESTION,
    INCREMENTAL_UPDATE,
    LATE_EVENT_CORRECTION,
    RECOMPUTATION,
    RECONCILIATION_CORRECTION
}
