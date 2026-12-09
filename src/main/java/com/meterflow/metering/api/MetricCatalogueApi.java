package com.meterflow.metering.api;

import java.util.Optional;
import java.util.UUID;

/**
 * Cross-module query contract allowing downstream modules to resolve billable metrics safely.
 */
public interface MetricCatalogueApi {

    Optional<MetricResponse> findActiveByOrganizationAndCode(UUID organizationId, String code);

    Optional<MetricResponse> findByOrganizationAndId(UUID organizationId, UUID metricId);
}

