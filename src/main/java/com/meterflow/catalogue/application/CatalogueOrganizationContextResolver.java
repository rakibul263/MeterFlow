package com.meterflow.catalogue.application;

import com.meterflow.catalogue.domain.CatalogueErrorCode;
import com.meterflow.catalogue.domain.CatalogueException;
import com.meterflow.customer.api.OrganizationAccessApi;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Resolves and authorizes the caller's target organization strictly from server-side
 * memberships without trusting client-supplied tenant identifiers.
 */
@Service
public class CatalogueOrganizationContextResolver {

    private final CurrentActorAccessor currentActorAccessor;
    private final OrganizationAccessApi organizationAccessApi;

    public CatalogueOrganizationContextResolver(
            CurrentActorAccessor currentActorAccessor,
            OrganizationAccessApi organizationAccessApi
    ) {
        this.currentActorAccessor = currentActorAccessor;
        this.organizationAccessApi = organizationAccessApi;
    }

    public AuthorizedTenant resolveAndAuthorize(String organizationHeader, OrganizationPermission requiredPermission) {
        AuthenticatedActor actor = currentActorAccessor.getRequiredActor();
        UUID organizationId;

        if (organizationHeader != null && !organizationHeader.isBlank()) {
            try {
                organizationId = UUID.fromString(organizationHeader.trim());
            } catch (IllegalArgumentException ex) {
                throw new CatalogueException(
                        CatalogueErrorCode.ORGANIZATION_CONTEXT_REQUIRED,
                        "X-Organization-Id header must be a valid UUID."
                );
            }
        } else {
            List<UUID> activeOrgIds = organizationAccessApi.findActiveOrganizationIds(actor.userId());
            if (activeOrgIds.isEmpty()) {
                throw new AccessDeniedException("User does not belong to any active organization.");
            }
            if (activeOrgIds.size() > 1) {
                throw new CatalogueException(
                        CatalogueErrorCode.ORGANIZATION_CONTEXT_REQUIRED,
                        "Multiple active organizations found; specify X-Organization-Id header."
                );
            }
            organizationId = activeOrgIds.get(0);
        }

        var role = organizationAccessApi.requirePermission(organizationId, requiredPermission);
        return new AuthorizedTenant(organizationId, actor.userId(), role.name());
    }

    public record AuthorizedTenant(UUID organizationId, UUID actorUserId, String actorRole) {
    }
}
