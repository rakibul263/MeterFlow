package com.meterflow.webhook.infrastructure.persistence;

import com.meterflow.webhook.api.WebhookEventType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "webhook_endpoint_event_subscriptions")
public class WebhookEndpointEventSubscriptionEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "webhook_endpoint_id", nullable = false, updatable = false)
    private UUID webhookEndpointId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Convert(converter = WebhookEventTypeConverter.class)
    @Column(name = "event_type", nullable = false, updatable = false, length = 60)
    private WebhookEventType eventType;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected WebhookEndpointEventSubscriptionEntity() {
    }

    public WebhookEndpointEventSubscriptionEntity(
            UUID id,
            UUID webhookEndpointId,
            UUID organizationId,
            WebhookEventType eventType,
            Instant createdAt
    ) {
        this.id = id;
        this.webhookEndpointId = webhookEndpointId;
        this.organizationId = organizationId;
        this.eventType = eventType;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getWebhookEndpointId() { return webhookEndpointId; }
    public UUID getOrganizationId() { return organizationId; }
    public WebhookEventType getEventType() { return eventType; }
    public Instant getCreatedAt() { return createdAt; }
}
