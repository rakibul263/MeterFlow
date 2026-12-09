package com.meterflow.invoicing.infrastructure.persistence;

import com.meterflow.invoicing.api.InvoiceHistoryEventType;
import com.meterflow.invoicing.api.InvoiceStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Append-only audit entry stored in {@code invoice_history}.
 */
@Entity
@Table(name = "invoice_history")
public class InvoiceHistoryEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private UUID invoiceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 40, updatable = false)
    private InvoiceHistoryEventType eventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 20, updatable = false)
    private InvoiceStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20, updatable = false)
    private InvoiceStatus toStatus;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "actor_identity", nullable = false, length = 120, updatable = false)
    private String actorIdentity;

    @Column(name = "reason", length = 500, updatable = false)
    private String reason;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", nullable = false, columnDefinition = "jsonb", updatable = false)
    private Map<String, Object> metadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected InvoiceHistoryEntity() {
    }

    public InvoiceHistoryEntity(
            UUID id,
            UUID organizationId,
            UUID invoiceId,
            InvoiceHistoryEventType eventType,
            InvoiceStatus fromStatus,
            InvoiceStatus toStatus,
            UUID actorUserId,
            String actorIdentity,
            String reason,
            Map<String, Object> metadata,
            Instant createdAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.invoiceId = invoiceId;
        this.eventType = eventType;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.actorUserId = actorUserId;
        this.actorIdentity = actorIdentity;
        this.reason = reason;
        this.metadata = metadata == null ? Map.of() : metadata;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getInvoiceId() { return invoiceId; }
    public InvoiceHistoryEventType getEventType() { return eventType; }
    public InvoiceStatus getFromStatus() { return fromStatus; }
    public InvoiceStatus getToStatus() { return toStatus; }
    public UUID getActorUserId() { return actorUserId; }
    public String getActorIdentity() { return actorIdentity; }
    public String getReason() { return reason; }
    public Map<String, Object> getMetadata() { return metadata; }
    public Instant getCreatedAt() { return createdAt; }
}
