package com.meterflow.metering.domain;

import com.meterflow.shared.exception.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Metering catalogue and event ingestion error codes mapped to RFC 9457 Problem Details.
 */
public enum MeteringErrorCode implements ErrorCode {

    METRIC_ALREADY_EXISTS(HttpStatus.CONFLICT, "metric-already-exists", "Billable metric code already exists"),
    METRIC_NOT_FOUND(HttpStatus.NOT_FOUND, "metric-not-found", "Billable metric not found"),
    METRIC_ARCHIVED(HttpStatus.CONFLICT, "metric-archived", "Billable metric is archived"),
    METRIC_IN_USE(HttpStatus.CONFLICT, "metric-in-use", "Billable metric cannot change structure after usage ingestion"),
    INVALID_METRIC_CONFIGURATION(HttpStatus.valueOf(422), "invalid-metric-configuration", "Invalid metric configuration"),
    INVALID_EVENT_PROPERTY(HttpStatus.valueOf(422), "invalid-event-property", "Invalid event property"),
    ORGANIZATION_CONTEXT_REQUIRED(HttpStatus.BAD_REQUEST, "organization-context-required", "Organization context required"),
    BATCH_SIZE_EXCEEDED(HttpStatus.BAD_REQUEST, "batch-size-exceeded", "Batch size exceeds permitted limit"),
    PAYLOAD_TOO_LARGE(HttpStatus.valueOf(413), "payload-too-large", "Request payload too large"),
    IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT, "idempotency-conflict", "Idempotency key reused with a different payload"),
    QUANTITY_INVALID(HttpStatus.valueOf(422), "quantity-invalid", "Usage quantity violates precision or range constraints"),
    EVENT_TIMESTAMP_OUT_OF_RANGE(HttpStatus.valueOf(422), "event-timestamp-out-of-range", "Event timestamp outside permitted ingestion window"),
    AGGREGATION_NOT_FOUND(HttpStatus.NOT_FOUND, "aggregation-not-found", "Usage aggregation result not found"),
    AGGREGATION_RUN_NOT_FOUND(HttpStatus.NOT_FOUND, "aggregation-run-not-found", "Aggregation run not found"),
    INVALID_AGGREGATION_WINDOW(HttpStatus.valueOf(422), "invalid-aggregation-window", "Invalid aggregation time window");

    private final HttpStatus status;
    private final String typeSlug;
    private final String title;

    MeteringErrorCode(HttpStatus status, String typeSlug, String title) {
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
