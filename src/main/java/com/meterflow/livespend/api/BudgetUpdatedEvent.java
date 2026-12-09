package com.meterflow.livespend.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain event published when a customer budget is created, updated, or deactivated.
 */
public record BudgetUpdatedEvent(
        UUID organizationId,
        UUID customerId,
        UUID budgetId,
        UUID subscriptionId,
        Instant occurredAt
) {
}
