package com.meterflow.webhook.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "webhook_endpoints")
public class WebhookEndpointEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", updatable = false)
    private UUID customerId;

    @Column(name = "url", nullable = false, length = 500)
    private String url;

    @Column(name = "description", length = 255)
    private String description;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "last_succeeded_at")
    private Instant lastSucceededAt;

    @Column(name = "last_failed_at")
    private Instant lastFailedAt;

    @Column(name = "deactivated_at")
    private Instant deactivatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected WebhookEndpointEntity() {
    }

    public WebhookEndpointEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            String url,
            String description,
            boolean active,
            Instant now
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.url = url;
        this.description = description;
        this.active = active;
        this.deactivatedAt = active ? null : now;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public String getUrl() { return url; }
    public String getDescription() { return description; }
    public boolean isActive() { return active; }
    public Instant getLastSucceededAt() { return lastSucceededAt; }
    public Instant getLastFailedAt() { return lastFailedAt; }
    public Instant getDeactivatedAt() { return deactivatedAt; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void updateConfiguration(String url, String description, Boolean active, Instant now) {
        if (url != null) {
            this.url = url;
        }
        if (description != null) {
            this.description = description.isBlank() ? null : description.trim();
        }
        if (active != null && active != this.active) {
            this.active = active;
            this.deactivatedAt = active ? null : now;
        }
        this.updatedAt = now;
    }

    public void deactivate(Instant now) {
        this.active = false;
        this.deactivatedAt = now;
        this.updatedAt = now;
    }

    public void recordDeliverySuccess(Instant now) {
        this.lastSucceededAt = now;
        this.updatedAt = now;
    }

    public void recordDeliveryFailure(Instant now) {
        this.lastFailedAt = now;
        this.updatedAt = now;
    }
}
