package com.meterflow.invoicing.api;

/**
 * Per-subscription processing status within a staged billing run.
 */
public enum BillingRunItemStatus {
    PENDING,
    PROCESSING,
    SUCCEEDED,
    FAILED,
    SKIPPED
}
