package com.meterflow.webhook.infrastructure.persistence;

import com.meterflow.webhook.api.WebhookSecretStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "webhook_endpoint_secrets")
public class WebhookEndpointSecretEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "webhook_endpoint_id", nullable = false, updatable = false)
    private UUID webhookEndpointId;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "secret_version", nullable = false, updatable = false)
    private int secretVersion;

    @Column(name = "key_prefix", nullable = false, updatable = false, length = 24)
    private String keyPrefix;

    @Column(name = "encrypted_secret", nullable = false, updatable = false, columnDefinition = "text")
    private String encryptedSecret;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private WebhookSecretStatus status;

    @Column(name = "grace_expires_at")
    private Instant graceExpiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected WebhookEndpointSecretEntity() {
    }

    public WebhookEndpointSecretEntity(
            UUID id,
            UUID webhookEndpointId,
            UUID organizationId,
            int secretVersion,
            String keyPrefix,
            String encryptedSecret,
            Instant createdAt
    ) {
        this.id = id;
        this.webhookEndpointId = webhookEndpointId;
        this.organizationId = organizationId;
        this.secretVersion = secretVersion;
        this.keyPrefix = keyPrefix;
        this.encryptedSecret = encryptedSecret;
        this.status = WebhookSecretStatus.ACTIVE;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getWebhookEndpointId() { return webhookEndpointId; }
    public UUID getOrganizationId() { return organizationId; }
    public int getSecretVersion() { return secretVersion; }
    public String getKeyPrefix() { return keyPrefix; }
    public String getEncryptedSecret() { return encryptedSecret; }
    public WebhookSecretStatus getStatus() { return status; }
    public Instant getGraceExpiresAt() { return graceExpiresAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public Instant getCreatedAt() { return createdAt; }

    public void moveToGrace(Instant graceExpiresAt) {
        this.status = WebhookSecretStatus.GRACE;
        this.graceExpiresAt = graceExpiresAt;
    }

    public void revoke(Instant now) {
        this.status = WebhookSecretStatus.REVOKED;
        this.revokedAt = now;
    }
}
