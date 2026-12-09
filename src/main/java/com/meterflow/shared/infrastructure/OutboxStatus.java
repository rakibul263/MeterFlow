package com.meterflow.shared.infrastructure;

/**
 * Delivery state of a row in {@code outbox_events}.
 */
public enum OutboxStatus {
    PENDING,
    PROCESSING,
    PUBLISHED,
    DEAD_LETTER
}

