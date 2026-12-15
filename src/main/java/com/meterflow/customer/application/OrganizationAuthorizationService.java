package com.meterflow.customer.application;

import com.meterflow.customer.api.OrganizationAccessApi;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.customer.api.OrganizationPermissionPolicy;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.customer.api.OrganizationSummary;
import com.meterflow.customer.domain.CustomerErrorCode;
import com.meterflow.customer.domain.CustomerException;
import com.meterflow.customer.domain.MembershipStatus;
import com.meterflow.customer.domain.Organization;
import com.meterflow.customer.domain.OrganizationMembership;
import com.meterflow.customer.infrastructure.OrganizationJpaRepository;
import com.meterflow.customer.infrastructure.OrganizationMembershipJpaRepository;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.CurrentActorAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Centralized multi-tenant organization membership and permission enforcement service.
 */
@Service
public class OrganizationAuthorizationService implements OrganizationAccessApi {

    private final OrganizationJpaRepository organizationRepository;
    private final OrganizationMembershipJpaRepository membershipRepository;
    private final CurrentActorAccessor currentActorAccessor;

    public OrganizationAuthorizationService(
            OrganizationJpaRepository organizationRepository,
            OrganizationMembershipJpaRepository membershipRepository,
            CurrentActorAccessor currentActorAccessor
    ) {
        this.organizationRepository = organizationRepository;
        this.membershipRepository = membershipRepository;
        this.currentActorAccessor = currentActorAccessor;
    }

    @Transactional(readOnly = true)
    public AuthorizedContext authorize(UUID organizationId, OrganizationPermission permission) {
        AuthenticatedActor actor = currentActorAccessor.getRequiredActor();

        OrganizationMembership membership = membershipRepository
                .findByOrganizationIdAndUserId(organizationId, actor.userId())
                .filter(OrganizationMembership::isActive)
                .orElseThrow(() -> new AccessDeniedException(
                        "User does not have active membership in organization"));

        Organization organization = organizationRepository.findById(organizationId)
                .orElseThrow(() -> new AccessDeniedException("Organization access denied"));

        if (!organization.isActive()) {
            throw new CustomerException(
                    CustomerErrorCode.ORGANIZATION_INACTIVE,
                    "Organization is currently " + organization.getStatus().name() + "."
            );
        }

        if (!OrganizationPermissionPolicy.hasPermission(membership.getRole(), permission)) {
            throw new AccessDeniedException(
                    "Missing required organization permission: " + permission.name());
        }

        return new AuthorizedContext(actor, organization, membership);
    }

    @Override
    @Transactional(readOnly = true)
    public OrganizationRole requirePermission(UUID organizationId, OrganizationPermission permission) {
        return authorize(organizationId, permission).membership().getRole();
    }

    @Override
    @Transactional(readOnly = true)
    public OrganizationSummary requireActiveOrganization(UUID organizationId) {
        AuthorizedContext ctx = authorize(organizationId, OrganizationPermission.ORG_READ);
        return toSummary(ctx.organization(), ctx.membership().getRole());
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isActiveMember(UUID organizationId, UUID userId) {
        return membershipRepository.findByOrganizationIdAndUserId(organizationId, userId)
                .map(m -> m.getStatus() == MembershipStatus.ACTIVE)
                .orElse(false);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> findActiveOrganizationIds(UUID userId) {
        return organizationRepository.findActiveOrganizationIdsByUserId(userId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<OrganizationSummary> findOrganization(UUID organizationId) {
        return organizationRepository.findById(organizationId)
                .map(org -> toSummary(org, resolveCurrentRole(organizationId)));
    }

    /**
     * Resolves the caller's membership role for an organization, or {@code null} when the
     * caller is unauthenticated or not an active member. Previously this always returned
     * {@code null}, which made role-based home redirects fall back to VIEWER and sent
     * OWNER/ADMIN users to the customer portal after login.
     */
    private OrganizationRole resolveCurrentRole(UUID organizationId) {
        return currentActorAccessor.getOptionalActor()
                .flatMap(actor -> membershipRepository
                        .findByOrganizationIdAndUserId(organizationId, actor.userId())
                        .filter(membership -> membership.getStatus() == MembershipStatus.ACTIVE))
                .map(OrganizationMembership::getRole)
                .orElse(null);
    }

    public static OrganizationSummary toSummary(Organization org, OrganizationRole myRole) {
        return new OrganizationSummary(
                org.getId(),
                org.getName(),
                org.getLegalName(),
                org.getSlug(),
                org.getStatus().name(),
                org.getContactEmail(),
                org.getContactPhone(),
                org.getCountryCode(),
                org.getTimezone(),
                myRole,
                org.getCreatedAt()
        );
    }

    public record AuthorizedContext(
            AuthenticatedActor actor,
            Organization organization,
            OrganizationMembership membership
    ) {
    }
}
