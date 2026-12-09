package com.meterflow.reporting.application;

import com.meterflow.customer.api.OrganizationAccessApi;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.customer.api.OrganizationSummary;
import com.meterflow.reporting.domain.ReportingErrorCode;
import com.meterflow.reporting.domain.ReportingException;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PlatformRole;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class ReportingContextResolver {

    private final CurrentActorAccessor currentActorAccessor;
    private final OrganizationAccessApi organizationAccessApi;

    public ReportingContextResolver(
            CurrentActorAccessor currentActorAccessor,
            OrganizationAccessApi organizationAccessApi
    ) {
        this.currentActorAccessor = currentActorAccessor;
        this.organizationAccessApi = organizationAccessApi;
    }

    public AuthorizedReportingTenant resolveOrgRead(String organizationHeader) {
        return resolve(organizationHeader, false);
    }

    public AuthorizedReportingTenant resolveAdminReporting(String organizationHeader) {
        return resolve(organizationHeader, true);
    }

    private AuthorizedReportingTenant resolve(String organizationHeader, boolean requireAdminRole) {
        AuthenticatedActor actor = currentActorAccessor.getRequiredActor();
        UUID organizationId = resolveOrganizationId(actor, organizationHeader);

        OrganizationRole role = organizationAccessApi.requirePermission(organizationId, OrganizationPermission.ORG_READ);
        OrganizationSummary org = organizationAccessApi.requireActiveOrganization(organizationId);

        if (requireAdminRole && role == OrganizationRole.VIEWER && actor.platformRole() != PlatformRole.PLATFORM_ADMIN) {
            throw new AccessDeniedException("VIEWER role cannot access administrative reporting endpoints.");
        }

        return new AuthorizedReportingTenant(organizationId, actor.userId(), role, actor.platformRole(), org);
    }

    private UUID resolveOrganizationId(AuthenticatedActor actor, String organizationHeader) {
        if (organizationHeader != null && !organizationHeader.isBlank()) {
            try {
                return UUID.fromString(organizationHeader.trim());
            } catch (IllegalArgumentException ex) {
                throw new ReportingException(
                        ReportingErrorCode.ORGANIZATION_CONTEXT_REQUIRED,
                        "X-Organization-Id header must be a valid UUID."
                );
            }
        }
        List<UUID> activeOrgIds = organizationAccessApi.findActiveOrganizationIds(actor.userId());
        if (activeOrgIds.isEmpty()) {
            throw new AccessDeniedException("User does not belong to any active organization.");
        }
        if (activeOrgIds.size() > 1) {
            throw new ReportingException(
                    ReportingErrorCode.ORGANIZATION_CONTEXT_REQUIRED,
                    "Multiple active organizations found; specify X-Organization-Id header."
            );
        }
        return activeOrgIds.get(0);
    }

    public record AuthorizedReportingTenant(
            UUID organizationId,
            UUID userId,
            OrganizationRole role,
            PlatformRole platformRole,
            OrganizationSummary organization
    ) {
    }
}
