package com.meterflow.subscription.domain;

import com.meterflow.shared.exception.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Subscription lifecycle error codes mapped to RFC 9457 Problem Details.
 */
public enum SubscriptionErrorCode implements ErrorCode {

    SUBSCRIPTION_ALREADY_EXISTS(HttpStatus.CONFLICT, "subscription-already-exists", "Active subscription already exists for customer and plan"),
    SUBSCRIPTION_NOT_FOUND(HttpStatus.NOT_FOUND, "subscription-not-found", "Subscription not found"),
    SUBSCRIPTION_CHANGE_NOT_FOUND(HttpStatus.NOT_FOUND, "subscription-change-not-found", "Scheduled subscription change not found"),
    PRORATION_NOT_FOUND(HttpStatus.NOT_FOUND, "proration-not-found", "Proration adjustment not found"),
    PLAN_VERSION_NOT_FOUND(HttpStatus.NOT_FOUND, "plan-version-not-found", "Pricing plan version not found"),
    PLAN_VERSION_NOT_ELIGIBLE(HttpStatus.valueOf(422), "plan-version-not-eligible", "Pricing plan version is not eligible for subscription"),
    UNSUPPORTED_BILLING_CYCLE(HttpStatus.valueOf(422), "unsupported-billing-cycle", "Unsupported or incompatible billing cycle"),
    INVALID_STATE_TRANSITION(HttpStatus.CONFLICT, "invalid-state-transition", "Invalid subscription state transition"),
    INVALID_SUBSCRIPTION_CHANGE(HttpStatus.valueOf(422), "invalid-subscription-change", "Invalid subscription plan or seat change"),
    DUPLICATE_SUBSCRIPTION_CHANGE(HttpStatus.CONFLICT, "duplicate-subscription-change", "Duplicate pending subscription change"),
    INVALID_PRORATION_WINDOW(HttpStatus.valueOf(422), "invalid-proration-window", "Effective timestamp falls outside active period window"),
    INVALID_TRIAL_CONFIGURATION(HttpStatus.valueOf(422), "invalid-trial-configuration", "Invalid subscription trial configuration"),
    ORGANIZATION_CONTEXT_REQUIRED(HttpStatus.BAD_REQUEST, "organization-context-required", "Organization context required");

    private final HttpStatus status;
    private final String typeSlug;
    private final String title;

    SubscriptionErrorCode(HttpStatus status, String typeSlug, String title) {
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
