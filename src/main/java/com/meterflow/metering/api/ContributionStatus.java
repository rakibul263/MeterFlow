package com.meterflow.metering.api;

/**
 * Outcome recorded for each persisted event evaluated against an aggregation window.
 */
public enum ContributionStatus {
    APPLIED,
    LATE_APPLIED,
    FILTERED_OUT,
    SKIPPED_NO_VALUE,
    BEYOND_GRACE_IGNORED
}
