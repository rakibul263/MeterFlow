package com.meterflow.catalogue.api;

import java.time.Instant;

/**
 * Optional metadata supplied when publishing a DRAFT pricing plan version.
 */
public record PublishPlanVersionRequest(
        Instant effectiveFrom
) {
}
