package com.meterflow.customer.api;

/**
 * Organization-scoped membership roles strictly separated from platform-level roles.
 */
public enum OrganizationRole {
    OWNER,
    ADMIN,
    BILLING_ADMIN,
    DEVELOPER,
    VIEWER
}
