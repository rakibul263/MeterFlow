package com.meterflow.credits.domain;

import com.meterflow.shared.exception.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Credits and Corrections module error codes mapped to RFC 9457 Problem Details.
 */
public enum CreditsErrorCode implements ErrorCode {

    CREDIT_ACCOUNT_NOT_FOUND(HttpStatus.NOT_FOUND, "credit-account-not-found", "Credit account not found"),
    CREDIT_ACCOUNT_INVALID_STATE(HttpStatus.CONFLICT, "credit-account-invalid-state", "Operation not permitted for current credit account status"),
    CREDIT_GRANT_NOT_FOUND(HttpStatus.NOT_FOUND, "credit-grant-not-found", "Credit grant not found"),
    UNVERIFIED_FUNDING_SOURCE(HttpStatus.valueOf(422), "unverified-funding-source", "Purchased credit requires an authorized confirmed funding reference"),
    INSUFFICIENT_CREDIT_BALANCE(HttpStatus.valueOf(422), "insufficient-credit-balance", "Available credit balance is insufficient"),
    INVALID_CREDIT_AMOUNT(HttpStatus.valueOf(422), "invalid-credit-amount", "Credit amount must be strictly positive"),
    INVALID_EXPIRATION_TIMESTAMP(HttpStatus.valueOf(422), "invalid-expiration-timestamp", "Credit expiration timestamp must be in the future"),
    CREDIT_APPLICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "credit-application-not-found", "Credit application not found"),
    INVOICE_NOT_ELIGIBLE_FOR_CREDIT(HttpStatus.valueOf(422), "invoice-not-eligible-for-credit", "Invoice is not finalized or not eligible for credit operation"),
    EXCEEDS_INVOICE_OUTSTANDING(HttpStatus.valueOf(422), "exceeds-invoice-outstanding", "Credit application exceeds remaining invoice outstanding amount"),
    CREDIT_NOTE_NOT_FOUND(HttpStatus.NOT_FOUND, "credit-note-not-found", "Credit note not found"),
    CREDIT_NOTE_IMMUTABLE(HttpStatus.CONFLICT, "credit-note-immutable", "Finalized credit note is immutable and cannot be modified"),
    INVALID_CREDIT_NOTE_STATE(HttpStatus.CONFLICT, "invalid-credit-note-state", "Invalid credit note state transition"),
    EXCEEDS_CORRECTABLE_AMOUNT(HttpStatus.valueOf(422), "exceeds-correctable-amount", "Credit note amount exceeds remaining correctable invoice limit"),
    INVALID_CREDIT_NOTE_LINES(HttpStatus.valueOf(422), "invalid-credit-note-lines", "Invalid credit note line item or tax specification"),
    DISPUTE_NOT_FOUND(HttpStatus.NOT_FOUND, "dispute-not-found", "Billing dispute not found"),
    INVALID_DISPUTE_STATE(HttpStatus.CONFLICT, "invalid-dispute-state", "Invalid dispute state transition"),
    CORRECTION_REQUEST_NOT_FOUND(HttpStatus.NOT_FOUND, "correction-request-not-found", "Correction request not found"),
    INVALID_CORRECTION_STATE(HttpStatus.CONFLICT, "invalid-correction-state", "Invalid correction request state transition"),
    DUPLICATE_ACTIVE_CORRECTION(HttpStatus.CONFLICT, "duplicate-active-correction", "An active correction request already targets the selected invoice scope"),
    REVERSAL_LIMIT_EXCEEDED(HttpStatus.valueOf(422), "reversal-limit-exceeded", "Requested reversal exceeds reversible remaining amount"),
    REFUND_NOT_ELIGIBLE(HttpStatus.valueOf(422), "refund-not-eligible", "Credit note is not finalized or not eligible for refund recording"),
    LATE_ADJUSTMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "late-adjustment-not-found", "Late-event adjustment not found"),
    INVALID_LATE_ADJUSTMENT_OPERATION(HttpStatus.CONFLICT, "invalid-late-adjustment-operation", "Late-event adjustment cannot execute requested settlement operation"),
    LEDGER_INVARIANT_VIOLATION(HttpStatus.valueOf(422), "ledger-invariant-violation", "Credit ledger accounting invariant violated"),
    ORGANIZATION_CONTEXT_REQUIRED(HttpStatus.BAD_REQUEST, "organization-context-required", "Organization context required");

    private final HttpStatus status;
    private final String typeSlug;
    private final String title;

    CreditsErrorCode(HttpStatus status, String typeSlug, String title) {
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
