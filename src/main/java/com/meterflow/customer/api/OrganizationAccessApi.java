package com.meterflow.customer.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public multi-tenant authorization and organization lookup boundary for downstream phases (Phases 3-11).
 */
public interface OrganizationAccessApi {

    OrganizationRole requirePermission(UUID organizationId, OrganizationPermission permission);

    OrganizationSummary requireActiveOrganization(UUID organizationId);

    boolean isActiveMember(UUID organizationId, UUID userId);

    List<UUID> findActiveOrganizationIds(UUID userId);

    Optional<OrganizationSummary> findOrganization(UUID organizationId);
}
