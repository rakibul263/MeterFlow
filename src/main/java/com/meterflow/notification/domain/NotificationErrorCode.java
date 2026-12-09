package com.meterflow.notification.domain;

import com.meterflow.shared.exception.ErrorCode;
import org.springframework.http.HttpStatus;

public enum NotificationErrorCode implements ErrorCode {

    ORGANIZATION_CONTEXT_REQUIRED(HttpStatus.BAD_REQUEST, "organization-context-required", "Organization context required"),
    NOTIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "notification-not-found", "Notification not found");

    private final HttpStatus status;
    private final String typeSlug;
    private final String title;

    NotificationErrorCode(HttpStatus status, String typeSlug, String title) {
        this.status = status;
        this.typeSlug = typeSlug;
        this.title = title;
    }

    @Override
    public String code() { return name(); }

    @Override
    public HttpStatus status() { return status; }

    @Override
    public String typeSlug() { return typeSlug; }

    @Override
    public String title() { return title; }
}
