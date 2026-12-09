package com.meterflow.invoicing.api;

/**
 * Lifecycle state of an orchestrated Spring Batch billing run.
 */
public enum BillingRunStatus {
    CREATED,
    RUNNING,
    COMPLETED,
    PARTIAL_FAILURE,
    FAILED,
    STOPPED
}
