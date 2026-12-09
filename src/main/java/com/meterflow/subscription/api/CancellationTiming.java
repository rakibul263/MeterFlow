package com.meterflow.subscription.api;

/**
 * Execution mode when cancelling an active, trialing, or paused subscription.
 */
public enum CancellationTiming {
    IMMEDIATE,
    END_OF_PERIOD
}
