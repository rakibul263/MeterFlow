package com.meterflow.metering.api;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Integration boundary for resolving billing period close timestamps (Phase 6 integration hook).
 * Phase 3 provides a default no-op implementation until subscription periods exist.
 */
public interface BillingPeriodBoundaryProvider {

    Optional<Instant> findClosedPeriodBoundary(UUID organizationId, UUID customerId, Instant eventTimestamp);
}

