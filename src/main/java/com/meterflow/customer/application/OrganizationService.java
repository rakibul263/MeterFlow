package com.meterflow.customer.application;

import com.meterflow.customer.api.CreateOrganizationRequest;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.customer.api.OrganizationSummary;
import com.meterflow.customer.api.UpdateOrganizationRequest;
import com.meterflow.customer.domain.CustomerErrorCode;
import com.meterflow.customer.domain.CustomerException;
import com.meterflow.customer.domain.Organization;
import com.meterflow.customer.domain.OrganizationMembership;
import com.meterflow.customer.domain.OrganizationStatus;
import com.meterflow.customer.domain.SlugGenerator;
import com.meterflow.customer.infrastructure.OrganizationJpaRepository;
import com.meterflow.customer.infrastructure.OrganizationMembershipJpaRepository;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.UuidV7Generator;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Application service for customer organization creation, retrieval, profile updates, and platform governance.
 */
@Service
public class OrganizationService {

    private final OrganizationJpaRepository organizationRepository;
    private final OrganizationMembershipJpaRepository membershipRepository;
    private final OrganizationAuthorizationService authorizationService;
    private final CurrentActorAccessor currentActorAccessor;
    private final AuditRecorder auditRecorder;
    private final ClockProvider clockProvider;

    public OrganizationService(
            OrganizationJpaRepository organizationRepository,
            OrganizationMembershipJpaRepository membershipRepository,
            OrganizationAuthorizationService authorizationService,
            CurrentActorAccessor currentActorAccessor,
            AuditRecorder auditRecorder,
            ClockProvider clockProvider
    ) {
        this.organizationRepository = organizationRepository;
        this.membershipRepository = membershipRepository;
        this.authorizationService = authorizationService;
        this.currentActorAccessor = currentActorAccessor;
        this.auditRecorder = auditRecorder;
        this.clockProvider = clockProvider;
    }

    @Transactional
    public OrganizationSummary createOrganizationForUser(
            UUID ownerUserId,
            String ownerEmail,
            String actorRole,
            CreateOrganizationRequest request,
            String clientIp
    ) {
        Instant now = clockProvider.now();
        String resolvedSlug = resolveUniqueSlug(request.name(), request.slug());
        String contactEmail = request.contactEmail() != null && !request.contactEmail().isBlank()
                ? request.contactEmail().trim().toLowerCase()
                : ownerEmail;
        String countryCode = request.countryCode() != null && !request.countryCode().isBlank()
                ? request.countryCode().trim().toUpperCase()
                : null;

        Organization org = new Organization(
                UuidV7Generator.next(),
                request.name().trim(),
                request.legalName() != null ? request.legalName().trim() : null,
                resolvedSlug,
                contactEmail,
                request.contactPhone() != null ? request.contactPhone().trim() : null,
                countryCode,
                request.timezone(),
                now
        );

        try {
            organizationRepository.saveAndFlush(org);
        } catch (DataIntegrityViolationException ex) {
            throw new CustomerException(
                    CustomerErrorCode.ORGANIZATION_SLUG_CONFLICT,
                    "Organization slug is already in use."
            );
        }

        OrganizationMembership ownerMembership = new OrganizationMembership(
                UuidV7Generator.next(),
                org.getId(),
                ownerUserId,
                OrganizationRole.OWNER,
                now
        );
        membershipRepository.save(ownerMembership);

        auditRecorder.record(new AuditEventCommand(
                ownerUserId,
                actorRole,
                org.getId(),
                "ORGANIZATION_CREATED",
                "Organization",
                org.getId(),
                Map.of("slug", resolvedSlug),
                clientIp
        ));

        return OrganizationAuthorizationService.toSummary(org, OrganizationRole.OWNER);
    }

    @Transactional(readOnly = true)
    public PagedResponse<OrganizationSummary> listMyOrganizations(int page, int size) {
        AuthenticatedActor actor = currentActorAccessor.getRequiredActor();
        PageRequest pageable = PageRequest.of(
                Math.max(0, page),
                Math.min(Math.max(1, size), 100),
                Sort.by(Sort.Direction.DESC, "createdAt")
        );
        Page<Organization> orgs = organizationRepository.findAccessibleByUserId(actor.userId(), pageable);
        Page<OrganizationSummary> mapped = orgs.map(org -> {
            OrganizationRole role = membershipRepository
                    .findByOrganizationIdAndUserId(org.getId(), actor.userId())
                    .map(OrganizationMembership::getRole)
                    .orElse(null);
            return OrganizationAuthorizationService.toSummary(org, role);
        });
        return PagedResponse.from(mapped);
    }

    @Transactional(readOnly = true)
    public OrganizationSummary getOrganization(UUID organizationId) {
        var ctx = authorizationService.authorize(organizationId, OrganizationPermission.ORG_READ);
        return OrganizationAuthorizationService.toSummary(ctx.organization(), ctx.membership().getRole());
    }

    @Transactional
    public OrganizationSummary updateOrganization(
            UUID organizationId,
            UpdateOrganizationRequest request,
            String clientIp
    ) {
        var ctx = authorizationService.authorize(organizationId, OrganizationPermission.ORG_UPDATE);
        Organization org = ctx.organization();
        org.updateProfile(
                request.name(),
                request.legalName(),
                request.contactEmail(),
                request.contactPhone(),
                request.countryCode(),
                request.timezone(),
                clockProvider.now()
        );

        auditRecorder.record(new AuditEventCommand(
                ctx.actor().userId(),
                ctx.membership().getRole().name(),
                org.getId(),
                "ORGANIZATION_UPDATED",
                "Organization",
                org.getId(),
                Map.of("name", org.getName()),
                clientIp
        ));

        return OrganizationAuthorizationService.toSummary(org, ctx.membership().getRole());
    }

    @Transactional(readOnly = true)
    public PagedResponse<OrganizationSummary> listAllOrganizationsForPlatformAdmin(int page, int size) {
        PageRequest pageable = PageRequest.of(
                Math.max(0, page),
                Math.min(Math.max(1, size), 100),
                Sort.by(Sort.Direction.DESC, "createdAt")
        );
        Page<OrganizationSummary> mapped = organizationRepository.findAll(pageable)
                .map(org -> OrganizationAuthorizationService.toSummary(org, null));
        return PagedResponse.from(mapped);
    }

    @Transactional
    public OrganizationSummary updateOrganizationStatusByPlatformAdmin(
            UUID organizationId,
            OrganizationStatus newStatus,
            String clientIp
    ) {
        AuthenticatedActor actor = currentActorAccessor.getRequiredActor();
        Organization org = organizationRepository.findById(organizationId)
                .orElseThrow(() -> new CustomerException(
                        CustomerErrorCode.ORGANIZATION_NOT_FOUND,
                        "Organization not found."
                ));
        OrganizationStatus previous = org.getStatus();
        org.changeStatus(newStatus, clockProvider.now());

        auditRecorder.record(new AuditEventCommand(
                actor.userId(),
                actor.platformRole().name(),
                org.getId(),
                "ORGANIZATION_STATUS_CHANGED",
                "Organization",
                org.getId(),
                Map.of("fromStatus", previous.name(), "toStatus", newStatus.name()),
                clientIp
        ));

        return OrganizationAuthorizationService.toSummary(org, null);
    }

    private String resolveUniqueSlug(String orgName, String explicitSlug) {
        if (explicitSlug != null && !explicitSlug.isBlank()) {
            String normalized = SlugGenerator.normalizeExplicit(explicitSlug);
            if (organizationRepository.existsBySlug(normalized)) {
                throw new CustomerException(
                        CustomerErrorCode.ORGANIZATION_SLUG_CONFLICT,
                        "Organization slug '" + normalized + "' already exists."
                );
            }
            return normalized;
        }
        String base = SlugGenerator.fromName(orgName);
        if (!organizationRepository.existsBySlug(base)) {
            return base;
        }
        for (int attempt = 0; attempt < 5; attempt++) {
            String suffix = UUID.randomUUID().toString().substring(0, 6);
            String candidate = base + "-" + suffix;
            if (!organizationRepository.existsBySlug(candidate)) {
                return candidate;
            }
        }
        return base + "-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
