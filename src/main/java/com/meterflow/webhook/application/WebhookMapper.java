package com.meterflow.webhook.application;

import com.meterflow.webhook.api.WebhookDeliveryAttemptResponse;
import com.meterflow.webhook.api.WebhookDeliveryResponse;
import com.meterflow.webhook.api.WebhookEndpointResponse;
import com.meterflow.webhook.api.WebhookEventType;
import com.meterflow.webhook.api.WebhookReplayRecordResponse;
import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryAttemptEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookDeliveryEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointEventSubscriptionEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointSecretEntity;
import com.meterflow.webhook.infrastructure.persistence.WebhookReplayRecordEntity;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class WebhookMapper {

    private WebhookMapper() {
    }

    public static WebhookEndpointResponse toEndpointResponse(
            WebhookEndpointEntity endpoint,
            List<WebhookEndpointEventSubscriptionEntity> subscriptions,
            WebhookEndpointSecretEntity activeSecret
    ) {
        Set<WebhookEventType> events = subscriptions.stream()
                .map(WebhookEndpointEventSubscriptionEntity::getEventType)
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        return new WebhookEndpointResponse(
                endpoint.getId(),
                endpoint.getOrganizationId(),
                endpoint.getCustomerId(),
                endpoint.getUrl(),
                endpoint.getDescription(),
                endpoint.isActive(),
                Set.copyOf(events),
                activeSecret != null ? activeSecret.getKeyPrefix() : null,
                activeSecret != null ? activeSecret.getSecretVersion() : 0,
                endpoint.getLastSucceededAt(),
                endpoint.getLastFailedAt(),
                endpoint.getDeactivatedAt(),
                endpoint.getVersion(),
                endpoint.getCreatedAt(),
                endpoint.getUpdatedAt()
        );
    }

    public static WebhookDeliveryResponse toDeliveryResponse(WebhookDeliveryEntity e) {
        return new WebhookDeliveryResponse(
                e.getId(),
                e.getOrganizationId(),
                e.getWebhookEventId(),
                e.getWebhookEndpointId(),
                e.getEventType(),
                e.getStatus(),
                e.getAttemptCount(),
                e.getNextRetryAt(),
                e.getLastAttemptAt(),
                e.getLastHttpStatus(),
                e.getLastFailureCategory(),
                e.getLastFailureReason(),
                e.getSucceededAt(),
                e.getVersion(),
                e.getCreatedAt(),
                e.getUpdatedAt()
        );
    }

    public static WebhookDeliveryAttemptResponse toAttemptResponse(WebhookDeliveryAttemptEntity e) {
        return new WebhookDeliveryAttemptResponse(
                e.getId(),
                e.getWebhookDeliveryId(),
                e.getAttemptNumber(),
                e.getTriggerType(),
                e.getSecretVersionUsed(),
                e.getSignedTimestamp(),
                e.getSignatureHeader(),
                e.getHttpStatus(),
                e.getDurationMs(),
                e.getResponseExcerpt(),
                e.getFailureCategory(),
                e.getRetryDecision(),
                e.getNextRetryAt(),
                e.getRequestedAt(),
                e.getRespondedAt()
        );
    }

    public static WebhookReplayRecordResponse toReplayResponse(WebhookReplayRecordEntity e) {
        return new WebhookReplayRecordResponse(
                e.getId(),
                e.getWebhookDeliveryId(),
                e.getWebhookEventId(),
                e.getAttemptId(),
                e.getRequestedByUserId(),
                e.getRequestedByIdentity(),
                e.getReason(),
                e.getIdempotencyKey(),
                e.getRequestedAt()
        );
    }
}
