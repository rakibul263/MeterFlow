package com.meterflow.metering.api;

/**
 * Downstream processing classification stored on persisted {@code usage_events}.
 */
public enum ProcessingStatus {
    PENDING,
    PROCESSED,
    LATE_ADJUSTMENT,
    EXPIRED_BEYOND_GRACE,
    FAILED
}

