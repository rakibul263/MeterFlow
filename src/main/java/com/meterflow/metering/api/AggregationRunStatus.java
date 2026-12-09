package com.meterflow.metering.api;

/**
 * Lifecycle state of an aggregation or reconciliation run.
 */
public enum AggregationRunStatus {
    RUNNING,
    COMPLETED,
    COMPLETED_WITH_MISMATCHES,
    FAILED
}
