package com.meterflow.reporting.domain;

import com.meterflow.shared.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum ReportingErrorCode implements ErrorCode {

    ORGANIZATION_CONTEXT_REQUIRED(HttpStatus.BAD_REQUEST, "organization-context-required", "Organization context is required"),
    CUSTOMER_NOT_FOUND(HttpStatus.NOT_FOUND, "customer-not-found", "Customer not found in active organization");

    private final HttpStatus status;
    private final String typeSlug;
    private final String title;

    ReportingErrorCode(HttpStatus status, String typeSlug, String title) {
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
