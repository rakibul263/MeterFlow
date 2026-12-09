package com.meterflow.catalogue.api;

import java.util.Optional;
import java.util.UUID;

/**
 * Public pricing evaluation facade for Phase 6+ billing, live spend, and simulation modules.
 */
public interface PricingEngineApi {

    PricingCalculationTraceResponse calculateAndRecord(
            UUID organizationId,
            UUID actorUserId,
            CalculatePricingRequest request
    );

    PricingCalculationTraceResponse evaluateDryRun(
            UUID organizationId,
            CalculatePricingRequest request,
            boolean allowDraftPreview
    );

    Optional<PricingCalculationTraceResponse> findCalculationTrace(
            UUID organizationId,
            UUID calculationId
    );
}
