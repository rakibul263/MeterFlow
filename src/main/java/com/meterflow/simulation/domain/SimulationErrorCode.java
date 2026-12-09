package com.meterflow.simulation.domain;

import com.meterflow.shared.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum SimulationErrorCode implements ErrorCode {

    ORGANIZATION_CONTEXT_REQUIRED(HttpStatus.BAD_REQUEST, "organization-context-required", "Organization context required"),
    SIMULATION_NOT_FOUND(HttpStatus.NOT_FOUND, "simulation-not-found", "Pricing simulation not found"),
    INVOICE_NOT_FOUND(HttpStatus.NOT_FOUND, "invoice-not-found", "Original invoice not found"),
    INVOICE_NOT_FINALIZED(HttpStatus.CONFLICT, "invoice-not-finalized", "Only FINALIZED invoices can serve as historical comparison baselines"),
    SUBSCRIPTION_NOT_FOUND(HttpStatus.NOT_FOUND, "subscription-not-found", "Subscription not found"),
    PERIOD_NOT_FOUND(HttpStatus.NOT_FOUND, "subscription-period-not-found", "Billing period not found"),
    PLAN_VERSION_NOT_FOUND(HttpStatus.NOT_FOUND, "plan-version-not-found", "Alternative pricing plan version not found"),
    CANDIDATE_VERSION_NOT_IMMUTABLE(HttpStatus.valueOf(422), "candidate-version-not-immutable", "Alternative pricing plan version must be immutable (PUBLISHED or ARCHIVED)"),
    CANDIDATE_PLAN_MISMATCH(HttpStatus.valueOf(422), "candidate-plan-mismatch", "Alternative version does not belong to specified alternative pricing plan"),
    CURRENCY_MISMATCH(HttpStatus.valueOf(422), "currency-mismatch", "Alternative pricing plan currency must match historical baseline currency"),
    INVALID_HISTORICAL_WINDOW(HttpStatus.valueOf(422), "invalid-historical-window", "Valid invoice, billing period, or historical window parameters are required"),
    MISSING_HISTORICAL_AGGREGATION(HttpStatus.valueOf(422), "missing-historical-aggregation", "Required historical Phase 4 usage aggregation data was not found for candidate plan metrics");

    private final HttpStatus status;
    private final String typeSlug;
    private final String title;

    SimulationErrorCode(HttpStatus status, String typeSlug, String title) {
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
