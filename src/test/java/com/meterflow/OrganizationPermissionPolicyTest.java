package com.meterflow;

import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.customer.api.OrganizationPermissionPolicy;
import com.meterflow.customer.api.OrganizationRole;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies centralized RBAC role-to-permission matrix and escalation protections.
 */
class OrganizationPermissionPolicyTest {

    @Test
    void ownerHasAllPermissionsAndViewerIsStrictlyReadOnly() {
        for (OrganizationPermission permission : OrganizationPermission.values()) {
            assertThat(OrganizationPermissionPolicy.hasPermission(OrganizationRole.OWNER, permission)).isTrue();
        }
        assertThat(OrganizationPermissionPolicy.hasPermission(OrganizationRole.VIEWER, OrganizationPermission.ORG_READ)).isTrue();
        assertThat(OrganizationPermissionPolicy.hasPermission(OrganizationRole.VIEWER, OrganizationPermission.MEMBER_READ)).isTrue();
        assertThat(OrganizationPermissionPolicy.hasPermission(OrganizationRole.VIEWER, OrganizationPermission.ORG_UPDATE)).isFalse();
        assertThat(OrganizationPermissionPolicy.hasPermission(OrganizationRole.VIEWER, OrganizationPermission.MEMBER_ADD)).isFalse();
        assertThat(OrganizationPermissionPolicy.hasPermission(OrganizationRole.VIEWER, OrganizationPermission.MEMBER_REMOVE)).isFalse();
    }

    @Test
    void billingAdminAndDeveloperHoldDistinctFutureScopedCapabilities() {
        assertThat(OrganizationPermissionPolicy.hasPermission(OrganizationRole.BILLING_ADMIN, OrganizationPermission.BILLING_MANAGE)).isTrue();
        assertThat(OrganizationPermissionPolicy.hasPermission(OrganizationRole.BILLING_ADMIN, OrganizationPermission.API_INTEGRATION_MANAGE)).isFalse();
        assertThat(OrganizationPermissionPolicy.hasPermission(OrganizationRole.BILLING_ADMIN, OrganizationPermission.MEMBER_REMOVE)).isFalse();

        assertThat(OrganizationPermissionPolicy.hasPermission(OrganizationRole.DEVELOPER, OrganizationPermission.API_INTEGRATION_MANAGE)).isTrue();
        assertThat(OrganizationPermissionPolicy.hasPermission(OrganizationRole.DEVELOPER, OrganizationPermission.BILLING_MANAGE)).isFalse();
    }

    @Test
    void adminCannotAssignOrModifyOwnerRole() {
        assertThat(OrganizationPermissionPolicy.canAssignRoleOnAdd(OrganizationRole.ADMIN, OrganizationRole.VIEWER)).isTrue();
        assertThat(OrganizationPermissionPolicy.canAssignRoleOnAdd(OrganizationRole.ADMIN, OrganizationRole.OWNER)).isFalse();
        assertThat(OrganizationPermissionPolicy.canAssignRoleOnAdd(OrganizationRole.OWNER, OrganizationRole.OWNER)).isTrue();

        assertThat(OrganizationPermissionPolicy.canChangeMemberRole(
                OrganizationRole.ADMIN, OrganizationRole.VIEWER, OrganizationRole.BILLING_ADMIN)).isTrue();
        assertThat(OrganizationPermissionPolicy.canChangeMemberRole(
                OrganizationRole.ADMIN, OrganizationRole.VIEWER, OrganizationRole.OWNER)).isFalse();
        assertThat(OrganizationPermissionPolicy.canChangeMemberRole(
                OrganizationRole.ADMIN, OrganizationRole.OWNER, OrganizationRole.VIEWER)).isFalse();

        assertThat(OrganizationPermissionPolicy.canRemoveMember(OrganizationRole.ADMIN, OrganizationRole.OWNER)).isFalse();
        assertThat(OrganizationPermissionPolicy.canRemoveMember(OrganizationRole.OWNER, OrganizationRole.OWNER)).isTrue();
    }
}
