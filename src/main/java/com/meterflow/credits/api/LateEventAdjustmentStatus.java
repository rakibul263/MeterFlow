package com.meterflow.credits.api;

public enum LateEventAdjustmentStatus {
    DETECTED,
    APPLIED_TO_CREDIT_NOTE,
    QUEUED_FOR_NEXT_INVOICE,
    SETTLED,
    IGNORED_ZERO
}
