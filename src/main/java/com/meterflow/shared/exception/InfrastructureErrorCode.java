package com.meterflow.shared.exception;

import org.springframework.http.HttpStatus;

/**
 * Core transport and infrastructure error codes for Phase 1.
 */
public enum InfrastructureErrorCode implements ErrorCode {

    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "validation-failed", "Request validation failed"),
    MALFORMED_REQUEST_BODY(HttpStatus.BAD_REQUEST, "malformed-request-body", "Malformed request body"),
    AUTHENTICATION_REQUIRED(HttpStatus.UNAUTHORIZED, "authentication-required", "Authentication required"),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "access-denied", "Access denied"),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "resource-not-found", "Resource not found"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "method-not-allowed", "Method not allowed"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported-media-type", "Unsupported media type"),
    PAYLOAD_TOO_LARGE(HttpStatus.valueOf(413), "payload-too-large", "Request payload too large"),
    CONFLICT(HttpStatus.CONFLICT, "conflict", "Conflict"),
    IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT, "idempotency-conflict", "Idempotency key reused with a different request payload"),
    CURRENCY_MISMATCH(HttpStatus.valueOf(422), "currency-mismatch", "Currency mismatch"),
    UNSUPPORTED_CURRENCY(HttpStatus.valueOf(422), "unsupported-currency", "Unsupported currency"),
    RATE_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "rate-limit-exceeded", "Rate limit exceeded"),
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "internal-server-error", "Internal server error");

    private final HttpStatus status;
    private final String typeSlug;
    private final String title;

    InfrastructureErrorCode(HttpStatus status, String typeSlug, String title) {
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
