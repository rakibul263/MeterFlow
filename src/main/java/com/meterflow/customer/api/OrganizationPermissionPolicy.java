package com.meterflow.customer.api;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Centralized role-to-permission policy and privilege-escalation guard for customer organizations.
 */
public final class OrganizationPermissionPolicy {

    private static final Map<OrganizationRole, Set<OrganizationPermission>> ROLE_PERMISSIONS;

    static {
        EnumMap<OrganizationRole, Set<OrganizationPermission>> map = new EnumMap<>(OrganizationRole.class);
        map.put(OrganizationRole.OWNER, EnumSet.allOf(OrganizationPermission.class));
        map.put(OrganizationRole.ADMIN, EnumSet.of(
                OrganizationPermission.ORG_READ,
                OrganizationPermission.ORG_UPDATE,
                OrganizationPermission.MEMBER_READ,
                OrganizationPermission.MEMBER_ADD,
                OrganizationPermission.MEMBER_ROLE_MANAGE,
                OrganizationPermission.MEMBER_REMOVE
        ));
        map.put(OrganizationRole.BILLING_ADMIN, EnumSet.of(
                OrganizationPermission.ORG_READ,
                OrganizationPermission.MEMBER_READ,
                OrganizationPermission.BILLING_MANAGE
        ));
        map.put(OrganizationRole.DEVELOPER, EnumSet.of(
                OrganizationPermission.ORG_READ,
                OrganizationPermission.MEMBER_READ,
                OrganizationPermission.API_INTEGRATION_MANAGE
        ));
        map.put(OrganizationRole.VIEWER, EnumSet.of(
                OrganizationPermission.ORG_READ,
                OrganizationPermission.MEMBER_READ
        ));
        ROLE_PERMISSIONS = Map.copyOf(map);
    }

    private OrganizationPermissionPolicy() {
    }

    public static Set<OrganizationPermission> permissionsFor(OrganizationRole role) {
        return ROLE_PERMISSIONS.getOrDefault(role, Set.of());
    }

    public static boolean hasPermission(OrganizationRole role, OrganizationPermission permission) {
        return permissionsFor(role).contains(permission);
    }

    public static boolean canAssignRoleOnAdd(OrganizationRole actorRole, OrganizationRole targetRole) {
        if (actorRole == OrganizationRole.OWNER) {
            return true;
        }
        return actorRole == OrganizationRole.ADMIN && targetRole != OrganizationRole.OWNER;
    }

    public static boolean canChangeMemberRole(
            OrganizationRole actorRole,
            OrganizationRole currentTargetRole,
            OrganizationRole newTargetRole
    ) {
        if (actorRole == OrganizationRole.OWNER) {
            return true;
        }
        return actorRole == OrganizationRole.ADMIN
                && currentTargetRole != OrganizationRole.OWNER
                && newTargetRole != OrganizationRole.OWNER;
    }

    public static boolean canRemoveMember(OrganizationRole actorRole, OrganizationRole targetRole) {
        if (actorRole == OrganizationRole.OWNER) {
            return true;
        }
        return actorRole == OrganizationRole.ADMIN && targetRole != OrganizationRole.OWNER;
    }
}
