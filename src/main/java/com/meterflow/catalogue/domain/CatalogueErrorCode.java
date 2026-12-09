package com.meterflow.catalogue.domain;

import com.meterflow.shared.exception.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Pricing catalogue and calculation engine error codes mapped to RFC 9457 Problem Details.
 */
public enum CatalogueErrorCode implements ErrorCode {

    PLAN_ALREADY_EXISTS(HttpStatus.CONFLICT, "plan-already-exists", "Pricing plan code already exists"),
    PLAN_NOT_FOUND(HttpStatus.NOT_FOUND, "plan-not-found", "Pricing plan not found"),
    PLAN_VERSION_NOT_FOUND(HttpStatus.NOT_FOUND, "plan-version-not-found", "Pricing plan version not found"),
    PLAN_VERSION_IMMUTABLE(HttpStatus.CONFLICT, "plan-version-immutable", "Published or archived plan version is immutable"),
    INVALID_STATE_TRANSITION(HttpStatus.CONFLICT, "invalid-state-transition", "Invalid pricing plan version state transition"),
    INVALID_PRICING_CONFIGURATION(HttpStatus.valueOf(422), "invalid-pricing-configuration", "Invalid pricing configuration"),
    UNSUPPORTED_CHARGE_TYPE(HttpStatus.valueOf(422), "unsupported-charge-type", "Unsupported charge calculation type"),
    QUANTITY_INVALID(HttpStatus.valueOf(422), "quantity-invalid", "Quantity violates pricing constraints"),
    USAGE_AGGREGATION_NOT_FOUND(HttpStatus.valueOf(422), "usage-aggregation-not-found", "Required aggregated usage result was not found"),
    AGGREGATION_CONTRACT_MISMATCH(HttpStatus.valueOf(422), "aggregation-contract-mismatch", "Aggregated usage contract does not match pricing component or window"),
    UNSUPPORTED_AGGREGATION_QUANTITY(HttpStatus.valueOf(422), "unsupported-aggregation-quantity", "Aggregated usage representation cannot be priced numerically"),
    PRICING_CALCULATION_NOT_FOUND(HttpStatus.NOT_FOUND, "pricing-calculation-not-found", "Pricing calculation result not found"),
    ORGANIZATION_CONTEXT_REQUIRED(HttpStatus.BAD_REQUEST, "organization-context-required", "Organization context required");

    private final HttpStatus status;
    private final String typeSlug;
    private final String title;

    CatalogueErrorCode(HttpStatus status, String typeSlug, String title) {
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
