package com.meterflow.webhook.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "webhook_replay_records")
public class WebhookReplayRecordEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "webhook_delivery_id", nullable = false, updatable = false)
    private UUID webhookDeliveryId;

    @Column(name = "webhook_event_id", nullable = false, updatable = false)
    private UUID webhookEventId;

    @Column(name = "attempt_id", updatable = false)
    private UUID attemptId;

    @Column(name = "requested_by_user_id", updatable = false)
    private UUID requestedByUserId;

    @Column(name = "requested_by_identity", nullable = false, updatable = false, length = 120)
    private String requestedByIdentity;

    @Column(name = "reason", nullable = false, updatable = false, length = 500)
    private String reason;

    @Column(name = "idempotency_key", updatable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    protected WebhookReplayRecordEntity() {
    }

    public WebhookReplayRecordEntity(
            UUID id,
            UUID organizationId,
            UUID webhookDeliveryId,
            UUID webhookEventId,
            UUID attemptId,
            UUID requestedByUserId,
            String requestedByIdentity,
            String reason,
            String idempotencyKey,
            Instant requestedAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.webhookDeliveryId = webhookDeliveryId;
        this.webhookEventId = webhookEventId;
        this.attemptId = attemptId;
        this.requestedByUserId = requestedByUserId;
        this.requestedByIdentity = requestedByIdentity;
        this.reason = reason;
        this.idempotencyKey = idempotencyKey;
        this.requestedAt = requestedAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getWebhookDeliveryId() { return webhookDeliveryId; }
    public UUID getWebhookEventId() { return webhookEventId; }
    public UUID getAttemptId() { return attemptId; }
    public UUID getRequestedByUserId() { return requestedByUserId; }
    public String getRequestedByIdentity() { return requestedByIdentity; }
    public String getReason() { return reason; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public Instant getRequestedAt() { return requestedAt; }
}
