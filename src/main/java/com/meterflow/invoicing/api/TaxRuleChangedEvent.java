package com.meterflow.invoicing.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain event published whenever an organization's tax rules are created or updated
 * so downstream caches can invalidate stale estimates cleanly.
 */
public record TaxRuleChangedEvent(
        UUID organizationId,
        UUID taxRuleId,
        String code,
        Instant effectiveAt
) {
}
