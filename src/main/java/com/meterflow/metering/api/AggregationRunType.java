package com.meterflow.metering.api;

/**
 * Classification of tracked aggregation execution runs.
 */
public enum AggregationRunType {
    INCREMENTAL_CATCHUP,
    RECOMPUTATION,
    RECONCILIATION
}
