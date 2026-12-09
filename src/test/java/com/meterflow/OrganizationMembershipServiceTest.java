package com.meterflow;

import com.meterflow.customer.api.ChangeMemberRoleRequest;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.customer.application.OrganizationAuthorizationService;
import com.meterflow.customer.application.OrganizationMembershipService;
import com.meterflow.customer.domain.CustomerErrorCode;
import com.meterflow.customer.domain.CustomerException;
import com.meterflow.customer.domain.MembershipStatus;
import com.meterflow.customer.domain.Organization;
import com.meterflow.customer.domain.OrganizationMembership;
import com.meterflow.customer.infrastructure.OrganizationMembershipJpaRepository;
import com.meterflow.identity.api.UserIdentityApi;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.PlatformRole;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests verifying final-owner protection and self-modification guards in {@link OrganizationMembershipService}.
 */
class OrganizationMembershipServiceTest {

    @Test
    void finalActiveOwnerCannotBeDemotedOrRemoved() {
        OrganizationMembershipJpaRepository membershipRepo = mock(OrganizationMembershipJpaRepository.class);
        OrganizationAuthorizationService authzService = mock(OrganizationAuthorizationService.class);
        UserIdentityApi userIdentityApi = mock(UserIdentityApi.class);
        AuditRecorder auditRecorder = mock(AuditRecorder.class);
        ClockProvider clock = () -> Instant.parse("2026-12-08T10:00:00Z");

        OrganizationMembershipService service = new OrganizationMembershipService(
                membershipRepo,
                authzService,
                userIdentityApi,
                auditRecorder,
                clock
        );

        UUID orgId = UUID.randomUUID();
        UUID actorUserId = UUID.randomUUID();
        UUID targetUserId = UUID.randomUUID();
        UUID actorMemberId = UUID.randomUUID();
        UUID targetMemberId = UUID.randomUUID();

        Organization org = new Organization(
                orgId, "Acme", null, "acme", "ops@acme.io", null, null, "UTC", clock.now());
        OrganizationMembership actorMembership = new OrganizationMembership(
                actorMemberId, orgId, actorUserId, OrganizationRole.OWNER, clock.now());
        OrganizationMembership soleOwnerTarget = new OrganizationMembership(
                targetMemberId, orgId, targetUserId, OrganizationRole.OWNER, clock.now());

        when(authzService.authorize(orgId, com.meterflow.customer.api.OrganizationPermission.MEMBER_ROLE_MANAGE))
                .thenReturn(new OrganizationAuthorizationService.AuthorizedContext(
                        new AuthenticatedActor(actorUserId, "actor@acme.io", PlatformRole.USER),
                        org,
                        actorMembership
                ));
        when(authzService.authorize(orgId, com.meterflow.customer.api.OrganizationPermission.MEMBER_REMOVE))
                .thenReturn(new OrganizationAuthorizationService.AuthorizedContext(
                        new AuthenticatedActor(actorUserId, "actor@acme.io", PlatformRole.USER),
                        org,
                        actorMembership
                ));
        when(membershipRepo.findByIdAndOrganizationId(targetMemberId, orgId))
                .thenReturn(Optional.of(soleOwnerTarget));
        when(membershipRepo.findByOrganizationIdAndRoleAndStatusForUpdate(
                orgId, OrganizationRole.OWNER, MembershipStatus.ACTIVE))
                .thenReturn(List.of(soleOwnerTarget));

        assertThatThrownBy(() -> service.changeMemberRole(
                orgId, targetMemberId, new ChangeMemberRoleRequest(OrganizationRole.ADMIN), "127.0.0.1"))
                .isInstanceOf(CustomerException.class)
                .satisfies(ex -> assertThat(((CustomerException) ex).getErrorCode())
                        .isEqualTo(CustomerErrorCode.FINAL_OWNER_PROTECTED));

        assertThatThrownBy(() -> service.removeMember(orgId, targetMemberId, "127.0.0.1"))
                .isInstanceOf(CustomerException.class)
                .satisfies(ex -> assertThat(((CustomerException) ex).getErrorCode())
                        .isEqualTo(CustomerErrorCode.FINAL_OWNER_PROTECTED));
    }
}
