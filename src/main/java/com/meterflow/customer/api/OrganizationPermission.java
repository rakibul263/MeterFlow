package com.meterflow.customer.api;

/**
 * Fine-grained organization permissions evaluated centrally via {@link OrganizationPermissionPolicy}.
 */
public enum OrganizationPermission {
    ORG_READ,
    ORG_UPDATE,
    MEMBER_READ,
    MEMBER_ADD,
    MEMBER_ROLE_MANAGE,
    MEMBER_REMOVE,
    BILLING_MANAGE,
    API_INTEGRATION_MANAGE
}
