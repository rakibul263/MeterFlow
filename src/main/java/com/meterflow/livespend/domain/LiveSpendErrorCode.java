package com.meterflow.livespend.domain;

import com.meterflow.shared.exception.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Live Spend and Budget domain error codes mapped to RFC 9457 Problem Details.
 */
public enum LiveSpendErrorCode implements ErrorCode {

    ORGANIZATION_CONTEXT_REQUIRED(HttpStatus.BAD_REQUEST, "organization-context-required", "Organization context required"),
    CUSTOMER_AMBIGUOUS(HttpStatus.BAD_REQUEST, "customer-ambiguous", "Customer or subscription disambiguation required"),
    SUBSCRIPTION_NOT_FOUND(HttpStatus.NOT_FOUND, "subscription-not-found", "Subscription not found"),
    NO_ACTIVE_SUBSCRIPTION(HttpStatus.NOT_FOUND, "no-active-subscription", "No active or trialing subscription found for live spend estimation"),
    METRIC_NOT_FOUND(HttpStatus.NOT_FOUND, "metric-not-found", "Billable metric not found in organization"),
    BUDGET_NOT_FOUND(HttpStatus.NOT_FOUND, "budget-not-found", "Customer budget not found"),
    INVALID_BUDGET_CONFIGURATION(HttpStatus.valueOf(422), "invalid-budget-configuration", "Invalid customer budget configuration"),
    BUDGET_INACTIVE(HttpStatus.CONFLICT, "budget-inactive", "Customer budget is deactivated"),
    CURRENCY_MISMATCH(HttpStatus.valueOf(422), "currency-mismatch", "Budget currency does not match subscription currency"),
    ESTIMATE_NOT_AVAILABLE(HttpStatus.valueOf(422), "estimate-not-available", "Live spend estimate cannot be computed for current subscription state");

    private final HttpStatus status;
    private final String typeSlug;
    private final String title;

    LiveSpendErrorCode(HttpStatus status, String typeSlug, String title) {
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
