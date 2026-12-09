package com.meterflow.customer.application;

import com.meterflow.customer.api.AddMemberRequest;
import com.meterflow.customer.api.ChangeMemberRoleRequest;
import com.meterflow.customer.api.OrganizationMemberResponse;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.customer.api.OrganizationPermissionPolicy;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.customer.domain.CustomerErrorCode;
import com.meterflow.customer.domain.CustomerException;
import com.meterflow.customer.domain.MembershipStatus;
import com.meterflow.customer.domain.OrganizationMembership;
import com.meterflow.customer.infrastructure.OrganizationMembershipJpaRepository;
import com.meterflow.identity.api.UserIdentityApi;
import com.meterflow.identity.api.UserSummary;
import com.meterflow.shared.api.AuditEventCommand;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.UuidV7Generator;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Manages organization memberships with strict escalation, self-change, and final-owner protections.
 */
@Service
public class OrganizationMembershipService {

    private final OrganizationMembershipJpaRepository membershipRepository;
    private final OrganizationAuthorizationService authorizationService;
    private final UserIdentityApi userIdentityApi;
    private final AuditRecorder auditRecorder;
    private final ClockProvider clockProvider;

    public OrganizationMembershipService(
            OrganizationMembershipJpaRepository membershipRepository,
            OrganizationAuthorizationService authorizationService,
            UserIdentityApi userIdentityApi,
            AuditRecorder auditRecorder,
            ClockProvider clockProvider
    ) {
        this.membershipRepository = membershipRepository;
        this.authorizationService = authorizationService;
        this.userIdentityApi = userIdentityApi;
        this.auditRecorder = auditRecorder;
        this.clockProvider = clockProvider;
    }

    @Transactional
    public OrganizationMemberResponse addMember(
            UUID organizationId,
            AddMemberRequest request,
            String clientIp
    ) {
        var ctx = authorizationService.authorize(organizationId, OrganizationPermission.MEMBER_ADD);
        OrganizationRole actorRole = ctx.membership().getRole();

        if (!OrganizationPermissionPolicy.canAssignRoleOnAdd(actorRole, request.role())) {
            throw new CustomerException(
                    CustomerErrorCode.ROLE_ESCALATION_FORBIDDEN,
                    "Only an organization OWNER can assign the OWNER role."
            );
        }

        UserSummary targetUser = userIdentityApi.findByEmail(request.email())
                .orElseThrow(() -> new CustomerException(
                        CustomerErrorCode.USER_NOT_FOUND,
                        "No registered user account found for the specified email."
                ));

        Instant now = clockProvider.now();
        Optional<OrganizationMembership> existingOpt = membershipRepository
                .findByOrganizationIdAndUserId(organizationId, targetUser.id());

        OrganizationMembership saved;
        if (existingOpt.isPresent()) {
            OrganizationMembership existing = existingOpt.get();
            if (existing.getStatus() != MembershipStatus.REMOVED) {
                throw new CustomerException(
                        CustomerErrorCode.MEMBERSHIP_ALREADY_EXISTS,
                        "User already holds a membership in this organization."
                );
            }
            existing.reactivateWithRole(request.role(), now);
            saved = membershipRepository.save(existing);
        } else {
            OrganizationMembership created = new OrganizationMembership(
                    UuidV7Generator.next(),
                    organizationId,
                    targetUser.id(),
                    request.role(),
                    now
            );
            saved = membershipRepository.save(created);
        }

        auditRecorder.record(new AuditEventCommand(
                ctx.actor().userId(),
                actorRole.name(),
                organizationId,
                "MEMBER_ADDED",
                "OrganizationMembership",
                saved.getId(),
                Map.of("targetUserId", targetUser.id().toString(), "role", request.role().name()),
                clientIp
        ));

        return toMemberResponse(saved, targetUser);
    }

    @Transactional(readOnly = true)
    public PagedResponse<OrganizationMemberResponse> listMembers(UUID organizationId, int page, int size) {
        authorizationService.authorize(organizationId, OrganizationPermission.MEMBER_READ);
        PageRequest pageable = PageRequest.of(
                Math.max(0, page),
                Math.min(Math.max(1, size), 100),
                Sort.by(Sort.Direction.ASC, "joinedAt")
        );
        Page<OrganizationMembership> memberships = membershipRepository.findByOrganizationIdAndStatus(
                organizationId,
                MembershipStatus.ACTIVE,
                pageable
        );
        return PagedResponse.from(memberships.map(m -> {
            UserSummary user = userIdentityApi.findById(m.getUserId()).orElse(null);
            return toMemberResponse(m, user);
        }));
    }

    @Transactional(readOnly = true)
    public OrganizationMemberResponse getMember(UUID organizationId, UUID memberId) {
        authorizationService.authorize(organizationId, OrganizationPermission.MEMBER_READ);
        OrganizationMembership membership = membershipRepository
                .findByIdAndOrganizationId(memberId, organizationId)
                .filter(OrganizationMembership::isActive)
                .orElseThrow(() -> new CustomerException(
                        CustomerErrorCode.MEMBER_NOT_FOUND,
                        "Organization member not found."
                ));
        UserSummary user = userIdentityApi.findById(membership.getUserId()).orElse(null);
        return toMemberResponse(membership, user);
    }

    @Transactional
    public OrganizationMemberResponse changeMemberRole(
            UUID organizationId,
            UUID memberId,
            ChangeMemberRoleRequest request,
            String clientIp
    ) {
        var ctx = authorizationService.authorize(organizationId, OrganizationPermission.MEMBER_ROLE_MANAGE);
        OrganizationRole actorRole = ctx.membership().getRole();

        OrganizationMembership target = membershipRepository
                .findByIdAndOrganizationId(memberId, organizationId)
                .filter(OrganizationMembership::isActive)
                .orElseThrow(() -> new CustomerException(
                        CustomerErrorCode.MEMBER_NOT_FOUND,
                        "Organization member not found."
                ));

        if (target.getUserId().equals(ctx.actor().userId())) {
            throw new CustomerException(
                    CustomerErrorCode.SELF_ROLE_MODIFICATION_FORBIDDEN,
                    "Users cannot modify their own organization membership role."
            );
        }

        OrganizationRole previousRole = target.getRole();
        OrganizationRole newRole = request.role();

        if (!OrganizationPermissionPolicy.canChangeMemberRole(actorRole, previousRole, newRole)) {
            throw new CustomerException(
                    CustomerErrorCode.ROLE_ESCALATION_FORBIDDEN,
                    "Insufficient permissions to change target member role."
            );
        }

        if (previousRole == OrganizationRole.OWNER && newRole != OrganizationRole.OWNER) {
            assertNotFinalActiveOwner(organizationId, target.getId());
        }

        target.changeRole(newRole, clockProvider.now());

        auditRecorder.record(new AuditEventCommand(
                ctx.actor().userId(),
                actorRole.name(),
                organizationId,
                "MEMBER_ROLE_CHANGED",
                "OrganizationMembership",
                target.getId(),
                Map.of(
                        "targetUserId", target.getUserId().toString(),
                        "fromRole", previousRole.name(),
                        "toRole", newRole.name()
                ),
                clientIp
        ));

        UserSummary user = userIdentityApi.findById(target.getUserId()).orElse(null);
        return toMemberResponse(target, user);
    }

    @Transactional
    public void removeMember(UUID organizationId, UUID memberId, String clientIp) {
        var ctx = authorizationService.authorize(organizationId, OrganizationPermission.MEMBER_REMOVE);
        OrganizationRole actorRole = ctx.membership().getRole();

        OrganizationMembership target = membershipRepository
                .findByIdAndOrganizationId(memberId, organizationId)
                .filter(OrganizationMembership::isActive)
                .orElseThrow(() -> new CustomerException(
                        CustomerErrorCode.MEMBER_NOT_FOUND,
                        "Organization member not found."
                ));

        if (target.getUserId().equals(ctx.actor().userId())) {
            throw new CustomerException(
                    CustomerErrorCode.SELF_ROLE_MODIFICATION_FORBIDDEN,
                    "Users cannot remove themselves via member administration."
            );
        }

        if (!OrganizationPermissionPolicy.canRemoveMember(actorRole, target.getRole())) {
            throw new CustomerException(
                    CustomerErrorCode.ROLE_ESCALATION_FORBIDDEN,
                    "Insufficient permissions to remove target member."
            );
        }

        if (target.getRole() == OrganizationRole.OWNER) {
            assertNotFinalActiveOwner(organizationId, target.getId());
        }

        target.markRemoved(clockProvider.now());

        auditRecorder.record(new AuditEventCommand(
                ctx.actor().userId(),
                actorRole.name(),
                organizationId,
                "MEMBER_REMOVED",
                "OrganizationMembership",
                target.getId(),
                Map.of("targetUserId", target.getUserId().toString(), "removedRole", target.getRole().name()),
                clientIp
        ));
    }

    private void assertNotFinalActiveOwner(UUID organizationId, UUID targetMemberId) {
        List<OrganizationMembership> activeOwners = membershipRepository
                .findByOrganizationIdAndRoleAndStatusForUpdate(
                        organizationId,
                        OrganizationRole.OWNER,
                        MembershipStatus.ACTIVE
                );
        boolean hasOtherOwner = activeOwners.stream()
                .anyMatch(owner -> !owner.getId().equals(targetMemberId));
        if (!hasOtherOwner) {
            throw new CustomerException(
                    CustomerErrorCode.FINAL_OWNER_PROTECTED,
                    "An organization must retain at least one active OWNER."
            );
        }
    }

    private OrganizationMemberResponse toMemberResponse(OrganizationMembership membership, UserSummary user) {
        return new OrganizationMemberResponse(
                membership.getId(),
                membership.getOrganizationId(),
                membership.getUserId(),
                user != null ? user.email() : null,
                user != null ? user.displayName() : null,
                membership.getRole(),
                membership.getStatus().name(),
                membership.getJoinedAt()
        );
    }
}
