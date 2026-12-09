package com.meterflow.invoicing.domain;

import com.meterflow.shared.exception.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Billing Engine and Invoice Management error codes mapped to RFC 9457 Problem Details.
 */
public enum InvoicingErrorCode implements ErrorCode {

    TAX_RULE_NOT_FOUND(HttpStatus.NOT_FOUND, "tax-rule-not-found", "Tax rule not found"),
    TAX_RULE_CONFLICT(HttpStatus.CONFLICT, "tax-rule-conflict", "Duplicate or conflicting tax rule"),
    INVALID_TAX_CONFIGURATION(HttpStatus.valueOf(422), "invalid-tax-configuration", "Invalid tax or VAT rule configuration"),
    BILLING_RUN_NOT_FOUND(HttpStatus.NOT_FOUND, "billing-run-not-found", "Billing run not found"),
    BILLING_RUN_INVALID_STATE(HttpStatus.CONFLICT, "billing-run-invalid-state", "Invalid billing run operation for current state"),
    BILLING_RUN_CONFLICT(HttpStatus.CONFLICT, "billing-run-conflict", "Billing run execution conflict"),
    INVOICE_NOT_FOUND(HttpStatus.NOT_FOUND, "invoice-not-found", "Invoice not found"),
    INVOICE_IMMUTABLE(HttpStatus.CONFLICT, "invoice-immutable", "Finalized invoice is immutable and cannot be modified"),
    INVALID_INVOICE_STATE(HttpStatus.CONFLICT, "invalid-invoice-state", "Invalid invoice state transition"),
    INVOICE_INVARIANT_VIOLATION(HttpStatus.valueOf(422), "invoice-invariant-violation", "Invoice financial or traceability invariant violated"),
    PRORATION_ALREADY_CONSUMED(HttpStatus.CONFLICT, "proration-already-consumed", "Proration adjustment has already been consumed by another invoice"),
    ELIGIBILITY_ERROR(HttpStatus.valueOf(422), "subscription-not-billable", "Subscription period is not eligible for invoicing"),
    ORGANIZATION_CONTEXT_REQUIRED(HttpStatus.BAD_REQUEST, "organization-context-required", "Organization context required");

    private final HttpStatus status;
    private final String typeSlug;
    private final String title;

    InvoicingErrorCode(HttpStatus status, String typeSlug, String title) {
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
