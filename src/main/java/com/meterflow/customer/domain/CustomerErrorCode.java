package com.meterflow.customer.domain;

import com.meterflow.shared.exception.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Customer organization and membership error codes mapped to RFC 9457 Problem Details.
 */
public enum CustomerErrorCode implements ErrorCode {

    ORGANIZATION_NOT_FOUND(HttpStatus.NOT_FOUND, "organization-not-found", "Organization not found"),
    ORGANIZATION_SLUG_CONFLICT(HttpStatus.CONFLICT, "organization-slug-conflict", "Organization slug already exists"),
    ORGANIZATION_INACTIVE(HttpStatus.FORBIDDEN, "organization-inactive", "Organization is not active"),
    MEMBERSHIP_ALREADY_EXISTS(HttpStatus.CONFLICT, "membership-already-exists", "User is already a member"),
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "member-not-found", "Organization member not found"),
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "user-not-found", "Target user account not found"),
    FINAL_OWNER_PROTECTED(HttpStatus.CONFLICT, "final-owner-protected", "Cannot remove or demote final owner"),
    ROLE_ESCALATION_FORBIDDEN(HttpStatus.FORBIDDEN, "role-escalation-forbidden", "Role assignment is not permitted"),
    SELF_ROLE_MODIFICATION_FORBIDDEN(HttpStatus.FORBIDDEN, "self-role-modification-forbidden", "Cannot modify your own membership role or remove yourself");

    private final HttpStatus status;
    private final String typeSlug;
    private final String title;

    CustomerErrorCode(HttpStatus status, String typeSlug, String title) {
        this.status = status;
        this.typeSlug = typeSlug;
        this.title = title;
    }

    @Override
    public String code() {
        return name();
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String typeSlug() {
        return typeSlug;
    }

    @Override
    public String title() {
        return title;
    }
}
