package com.meterflow.webhook.infrastructure;

import com.meterflow.webhook.api.WebhookEventType;
import com.meterflow.webhook.api.WebhookFailureCategory;

import java.time.Duration;
import java.util.UUID;

public interface WebhookHttpTransport {

    TransportResult dispatch(TransportRequest request);

    record TransportRequest(
            UUID deliveryId,
            UUID eventId,
            WebhookEventType eventType,
            String url,
            String rawPayload,
            long timestampEpochSeconds,
            String signatureHeader,
            boolean requireHttps,
            boolean allowPrivateTargets,
            Duration connectTimeout,
            Duration readTimeout,
            int maxResponseBytes
    ) {
    }

    record TransportResult(
            Integer httpStatus,
            WebhookFailureCategory failureCategory,
            String responseExcerpt,
            Long retryAfterSeconds,
            long durationMs,
            String failureDetail
    ) {
    }
}
