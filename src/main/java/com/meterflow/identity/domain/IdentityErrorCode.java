package com.meterflow.identity.domain;

import com.meterflow.shared.exception.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Identity domain error codes mapped to RFC 9457 Problem Details.
 */
public enum IdentityErrorCode implements ErrorCode {

    EMAIL_ALREADY_REGISTERED(HttpStatus.CONFLICT, "email-already-registered", "Email already registered"),
    WEAK_PASSWORD(HttpStatus.BAD_REQUEST, "weak-password", "Password does not meet security requirements"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "invalid-credentials", "Invalid authentication credentials"),
    INVALID_CURRENT_PASSWORD(HttpStatus.BAD_REQUEST, "invalid-current-password", "Current password is incorrect"),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "invalid-refresh-token", "Refresh token is invalid or expired"),
    TOKEN_REUSE_DETECTED(HttpStatus.UNAUTHORIZED, "token-reuse-detected", "Refresh token reuse detected");

    private final HttpStatus status;
    private final String typeSlug;
    private final String title;

    IdentityErrorCode(HttpStatus status, String typeSlug, String title) {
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
