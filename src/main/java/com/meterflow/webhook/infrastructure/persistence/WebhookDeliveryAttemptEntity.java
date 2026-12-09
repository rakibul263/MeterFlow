package com.meterflow.webhook.infrastructure.persistence;

import com.meterflow.webhook.api.WebhookAttemptTriggerType;
import com.meterflow.webhook.api.WebhookFailureCategory;
import com.meterflow.webhook.api.WebhookRetryDecision;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "webhook_delivery_attempts")
public class WebhookDeliveryAttemptEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "webhook_delivery_id", nullable = false, updatable = false)
    private UUID webhookDeliveryId;

    @Column(name = "attempt_number", nullable = false, updatable = false)
    private int attemptNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", nullable = false, updatable = false, length = 25)
    private WebhookAttemptTriggerType triggerType;

    @Column(name = "secret_version_used", nullable = false, updatable = false)
    private int secretVersionUsed;

    @Column(name = "signed_timestamp", nullable = false, updatable = false)
    private long signedTimestamp;

    @Column(name = "signature_header", nullable = false, updatable = false, length = 160)
    private String signatureHeader;

    @Column(name = "http_status", updatable = false)
    private Integer httpStatus;

    @Column(name = "duration_ms", updatable = false)
    private Integer durationMs;

    @Column(name = "response_excerpt", updatable = false, length = 4096)
    private String responseExcerpt;

    @Enumerated(EnumType.STRING)
    @Column(name = "failure_category", nullable = false, updatable = false, length = 40)
    private WebhookFailureCategory failureCategory;

    @Enumerated(EnumType.STRING)
    @Column(name = "retry_decision", nullable = false, updatable = false, length = 30)
    private WebhookRetryDecision retryDecision;

    @Column(name = "next_retry_at", updatable = false)
    private Instant nextRetryAt;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    @Column(name = "responded_at", updatable = false)
    private Instant respondedAt;

    protected WebhookDeliveryAttemptEntity() {
    }

    public WebhookDeliveryAttemptEntity(
            UUID id,
            UUID organizationId,
            UUID webhookDeliveryId,
            int attemptNumber,
            WebhookAttemptTriggerType triggerType,
            int secretVersionUsed,
            long signedTimestamp,
            String signatureHeader,
            Integer httpStatus,
            Integer durationMs,
            String responseExcerpt,
            WebhookFailureCategory failureCategory,
            WebhookRetryDecision retryDecision,
            Instant nextRetryAt,
            Instant requestedAt,
            Instant respondedAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.webhookDeliveryId = webhookDeliveryId;
        this.attemptNumber = attemptNumber;
        this.triggerType = triggerType;
        this.secretVersionUsed = secretVersionUsed;
        this.signedTimestamp = signedTimestamp;
        this.signatureHeader = signatureHeader;
        this.httpStatus = httpStatus;
        this.durationMs = durationMs;
        this.responseExcerpt = responseExcerpt != null && responseExcerpt.length() > 4096
                ? responseExcerpt.substring(0, 4096)
                : responseExcerpt;
        this.failureCategory = failureCategory;
        this.retryDecision = retryDecision;
        this.nextRetryAt = nextRetryAt;
        this.requestedAt = requestedAt;
        this.respondedAt = respondedAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getWebhookDeliveryId() { return webhookDeliveryId; }
    public int getAttemptNumber() { return attemptNumber; }
    public WebhookAttemptTriggerType getTriggerType() { return triggerType; }
    public int getSecretVersionUsed() { return secretVersionUsed; }
    public long getSignedTimestamp() { return signedTimestamp; }
    public String getSignatureHeader() { return signatureHeader; }
    public Integer getHttpStatus() { return httpStatus; }
    public Integer getDurationMs() { return durationMs; }
    public String getResponseExcerpt() { return responseExcerpt; }
    public WebhookFailureCategory getFailureCategory() { return failureCategory; }
    public WebhookRetryDecision getRetryDecision() { return retryDecision; }
    public Instant getNextRetryAt() { return nextRetryAt; }
    public Instant getRequestedAt() { return requestedAt; }
    public Instant getRespondedAt() { return respondedAt; }
}
