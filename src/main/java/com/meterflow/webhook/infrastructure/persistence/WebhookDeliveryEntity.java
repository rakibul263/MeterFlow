package com.meterflow.webhook.infrastructure.persistence;

import com.meterflow.webhook.api.WebhookDeliveryStatus;
import com.meterflow.webhook.api.WebhookEventType;
import com.meterflow.webhook.api.WebhookFailureCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "webhook_deliveries")
public class WebhookDeliveryEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "webhook_event_id", nullable = false, updatable = false)
    private UUID webhookEventId;

    @Column(name = "webhook_endpoint_id", nullable = false, updatable = false)
    private UUID webhookEndpointId;

    @Column(name = "signing_secret_id", nullable = false)
    private UUID signingSecretId;

    @Convert(converter = WebhookEventTypeConverter.class)
    @Column(name = "event_type", nullable = false, updatable = false, length = 60)
    private WebhookEventType eventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private WebhookDeliveryStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_retry_at")
    private Instant nextRetryAt;

    @Column(name = "processing_started_at")
    private Instant processingStartedAt;

    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    @Column(name = "last_http_status")
    private Integer lastHttpStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "last_failure_category", length = 40)
    private WebhookFailureCategory lastFailureCategory;

    @Column(name = "last_failure_reason", length = 500)
    private String lastFailureReason;

    @Column(name = "succeeded_at")
    private Instant succeededAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected WebhookDeliveryEntity() {
    }

    public WebhookDeliveryEntity(
            UUID id,
            UUID organizationId,
            UUID webhookEventId,
            UUID webhookEndpointId,
            UUID signingSecretId,
            WebhookEventType eventType,
            WebhookDeliveryStatus status,
            int attemptCount,
            Instant nextRetryAt,
            Instant createdAt,
            Instant updatedAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.webhookEventId = webhookEventId;
        this.webhookEndpointId = webhookEndpointId;
        this.signingSecretId = signingSecretId;
        this.eventType = eventType;
        this.status = status;
        this.attemptCount = attemptCount;
        this.nextRetryAt = nextRetryAt;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getWebhookEventId() { return webhookEventId; }
    public UUID getWebhookEndpointId() { return webhookEndpointId; }
    public UUID getSigningSecretId() { return signingSecretId; }
    public WebhookEventType getEventType() { return eventType; }
    public WebhookDeliveryStatus getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public Instant getNextRetryAt() { return nextRetryAt; }
    public Instant getProcessingStartedAt() { return processingStartedAt; }
    public Instant getLeaseExpiresAt() { return leaseExpiresAt; }
    public Instant getLastAttemptAt() { return lastAttemptAt; }
    public Integer getLastHttpStatus() { return lastHttpStatus; }
    public WebhookFailureCategory getLastFailureCategory() { return lastFailureCategory; }
    public String getLastFailureReason() { return lastFailureReason; }
    public Instant getSucceededAt() { return succeededAt; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public int beginAttempt(UUID secretIdForAttempt, Instant now, Instant leaseExpiresAt) {
        this.status = WebhookDeliveryStatus.PROCESSING;
        if (secretIdForAttempt != null) {
            this.signingSecretId = secretIdForAttempt;
        }
        this.attemptCount += 1;
        this.processingStartedAt = now;
        this.leaseExpiresAt = leaseExpiresAt;
        this.lastAttemptAt = now;
        this.nextRetryAt = null;
        this.updatedAt = now;
        return this.attemptCount;
    }

    public void markSucceeded(int httpStatus, Instant now) {
        this.status = WebhookDeliveryStatus.SUCCEEDED;
        this.processingStartedAt = null;
        this.leaseExpiresAt = null;
        this.nextRetryAt = null;
        this.lastHttpStatus = httpStatus;
        this.lastFailureCategory = WebhookFailureCategory.NONE;
        this.lastFailureReason = null;
        this.succeededAt = now;
        this.updatedAt = now;
    }

    public void markRetryScheduled(
            Integer httpStatus,
            WebhookFailureCategory category,
            String reason,
            Instant nextRetryAt,
            Instant now
    ) {
        this.status = WebhookDeliveryStatus.RETRY_SCHEDULED;
        this.processingStartedAt = null;
        this.leaseExpiresAt = null;
        this.lastHttpStatus = httpStatus;
        this.lastFailureCategory = category;
        this.lastFailureReason = truncateReason(reason);
        this.nextRetryAt = nextRetryAt;
        this.updatedAt = now;
    }

    public void markFailedPermanently(
            Integer httpStatus,
            WebhookFailureCategory category,
            String reason,
            Instant now
    ) {
        this.status = WebhookDeliveryStatus.FAILED_PERMANENTLY;
        this.processingStartedAt = null;
        this.leaseExpiresAt = null;
        this.nextRetryAt = null;
        this.lastHttpStatus = httpStatus;
        this.lastFailureCategory = category;
        this.lastFailureReason = truncateReason(reason);
        this.updatedAt = now;
    }

    public void markCancelled(String reason, Instant now) {
        this.status = WebhookDeliveryStatus.CANCELLED;
        this.processingStartedAt = null;
        this.leaseExpiresAt = null;
        this.nextRetryAt = null;
        this.lastFailureCategory = WebhookFailureCategory.NONE;
        this.lastFailureReason = truncateReason(reason);
        this.updatedAt = now;
    }

    public void reclaimStaleLease(Instant now) {
        this.status = WebhookDeliveryStatus.RETRY_SCHEDULED;
        this.processingStartedAt = null;
        this.leaseExpiresAt = null;
        this.nextRetryAt = now;
        this.lastFailureCategory = WebhookFailureCategory.TIMEOUT;
        this.lastFailureReason = "Reclaimed orphaned PROCESSING lease after worker timeout/restart";
        this.updatedAt = now;
    }

    private static String truncateReason(String raw) {
        if (raw == null) return null;
        return raw.length() > 495 ? raw.substring(0, 495) : raw;
    }
}
