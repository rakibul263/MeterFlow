package com.meterflow.webhook.infrastructure.persistence;

import com.meterflow.webhook.api.WebhookEventType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "webhook_events")
public class WebhookEventEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", updatable = false)
    private UUID customerId;

    @Column(name = "source_event_id", nullable = false, updatable = false)
    private UUID sourceEventId;

    @Convert(converter = WebhookEventTypeConverter.class)
    @Column(name = "event_type", nullable = false, updatable = false, length = 60)
    private WebhookEventType eventType;

    @Column(name = "api_version", nullable = false, updatable = false, length = 20)
    private String apiVersion;

    @Column(name = "resource_id", nullable = false, updatable = false)
    private UUID resourceId;

    @Column(name = "raw_payload", nullable = false, updatable = false, columnDefinition = "text")
    private String rawPayload;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> payload;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected WebhookEventEntity() {
    }

    public WebhookEventEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID sourceEventId,
            WebhookEventType eventType,
            String apiVersion,
            UUID resourceId,
            String rawPayload,
            Map<String, Object> payload,
            Instant occurredAt,
            Instant createdAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.sourceEventId = sourceEventId;
        this.eventType = eventType;
        this.apiVersion = apiVersion;
        this.resourceId = resourceId;
        this.rawPayload = rawPayload;
        this.payload = payload;
        this.occurredAt = occurredAt;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getSourceEventId() { return sourceEventId; }
    public WebhookEventType getEventType() { return eventType; }
    public String getApiVersion() { return apiVersion; }
    public UUID getResourceId() { return resourceId; }
    public String getRawPayload() { return rawPayload; }
    public Map<String, Object> getPayload() { return payload; }
    public Instant getOccurredAt() { return occurredAt; }
    public Instant getCreatedAt() { return createdAt; }
}
