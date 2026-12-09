package com.meterflow.payments.domain;

import com.meterflow.shared.exception.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Payment and dunning domain error codes mapped deterministically to RFC 9457 Problem Details.
 */
public enum PaymentErrorCode implements ErrorCode {

    ORGANIZATION_CONTEXT_REQUIRED(HttpStatus.BAD_REQUEST, "organization-context-required", "Organization context required"),
    INVOICE_NOT_FOUND(HttpStatus.NOT_FOUND, "invoice-not-found", "Invoice not found"),
    PAYMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "payment-not-found", "Payment not found"),
    DUNNING_RECORD_NOT_FOUND(HttpStatus.NOT_FOUND, "dunning-record-not-found", "Dunning record not found"),
    INVOICE_NOT_PAYABLE(HttpStatus.CONFLICT, "invoice-not-payable", "Invoice is not finalized or payable"),
    INVOICE_ALREADY_SETTLED(HttpStatus.CONFLICT, "invoice-already-settled", "Invoice has no remaining payable balance"),
    PAYMENT_ALREADY_IN_FLIGHT(HttpStatus.CONFLICT, "payment-already-in-flight", "An active or pending-review payment already exists for this invoice"),
    PAYMENT_EXCEEDS_OUTSTANDING_BALANCE(HttpStatus.valueOf(422), "payment-exceeds-outstanding-balance", "Requested payment amount exceeds remaining invoice payable balance"),
    CURRENCY_MISMATCH(HttpStatus.valueOf(422), "currency-mismatch", "Requested currency does not match invoice currency"),
    INVALID_PAYMENT_AMOUNT(HttpStatus.valueOf(422), "invalid-payment-amount", "Payment amount must be positive and compatible with currency minor units"),
    INVALID_STATE_TRANSITION(HttpStatus.CONFLICT, "invalid-state-transition", "Invalid payment or dunning state transition"),
    PARTIAL_PAYMENTS_DISABLED(HttpStatus.valueOf(422), "partial-payments-disabled", "Partial payments are not enabled for this configuration"),
    REACTIVATION_BLOCKED(HttpStatus.CONFLICT, "reactivation-blocked", "Account reactivation blocked by unresolved dunning or hold"),
    IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT, "idempotency-conflict", "Idempotency-Key reused with different request payload"),
    PLATFORM_ADMIN_REQUIRED(HttpStatus.FORBIDDEN, "platform-admin-required", "Platform administrator privilege required");

    private final HttpStatus status;
    private final String typeSlug;
    private final String title;

    PaymentErrorCode(HttpStatus status, String typeSlug, String title) {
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
