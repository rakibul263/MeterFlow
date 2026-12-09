package com.meterflow.catalogue.api;

import java.util.Optional;
import java.util.UUID;

/**
 * Cross-module read contract allowing downstream modules (Phases 6-11) to inspect pricing plans safely.
 */
public interface PlanCatalogueQueryApi {

    Optional<PricingPlanResponse> findPlan(UUID organizationId, UUID planId);

    Optional<PricingPlanVersionResponse> findPlanVersion(UUID organizationId, UUID versionId);
}
