package com.meterflow.metering.api;

/**
 * Late-arrival classification assigned at ingestion relative to period close and the 72-hour grace window.
 */
public enum LateArrivalStatus {
    ON_TIME,
    LATE_WITHIN_GRACE,
    BEYOND_GRACE_WINDOW,
    PENDING_PERIOD_RESOLUTION
}

