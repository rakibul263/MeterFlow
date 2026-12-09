package com.meterflow.livespend.application;

import com.meterflow.customer.api.OrganizationAccessApi;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.livespend.domain.LiveSpendErrorCode;
import com.meterflow.livespend.domain.LiveSpendException;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Server-side organization resolution and RBAC enforcement for all live-spend and budget APIs.
 */
@Service
public class LiveSpendOrganizationContextResolver {

    private final CurrentActorAccessor currentActorAccessor;
    private final OrganizationAccessApi organizationAccessApi;

    public LiveSpendOrganizationContextResolver(
            CurrentActorAccessor currentActorAccessor,
            OrganizationAccessApi organizationAccessApi
    ) {
        this.currentActorAccessor = currentActorAccessor;
        this.organizationAccessApi = organizationAccessApi;
    }

    public AuthorizedTenant resolveAndAuthorize(String organizationHeader, OrganizationPermission permission) {
        AuthenticatedActor actor = currentActorAccessor.getRequiredActor();
        UUID organizationId;

        if (organizationHeader != null && !organizationHeader.isBlank()) {
            try {
                organizationId = UUID.fromString(organizationHeader.trim());
            } catch (IllegalArgumentException ex) {
                throw new LiveSpendException(
                        LiveSpendErrorCode.ORGANIZATION_CONTEXT_REQUIRED,
                        "X-Organization-Id header must be a valid UUID."
                );
            }
        } else {
            List<UUID> activeOrgIds = organizationAccessApi.findActiveOrganizationIds(actor.userId());
            if (activeOrgIds.isEmpty()) {
                throw new AccessDeniedException("User does not belong to any active organization.");
            }
            if (activeOrgIds.size() > 1) {
                throw new LiveSpendException(
                        LiveSpendErrorCode.ORGANIZATION_CONTEXT_REQUIRED,
                        "Multiple active organizations found; specify X-Organization-Id header."
                );
            }
            organizationId = activeOrgIds.get(0);
        }

        var role = organizationAccessApi.requirePermission(organizationId, permission);
        organizationAccessApi.requireActiveOrganization(organizationId);
        return new AuthorizedTenant(organizationId, actor.userId(), role.name(), actor.email());
    }

    public record AuthorizedTenant(UUID organizationId, UUID actorUserId, String actorRole, String actorEmail) {
    }
}
