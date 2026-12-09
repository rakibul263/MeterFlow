package com.meterflow.metering.domain;

import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.ProcessingStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Immutable persisted raw usage event record in {@code usage_events}.
 */
@Entity
@Table(name = "usage_events")
public class UsageEvent {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "metric_id", nullable = false, updatable = false)
    private UUID metricId;

    @Column(name = "metric_code_snapshot", nullable = false, updatable = false, length = 100)
    private String metricCodeSnapshot;

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @Column(name = "quantity", nullable = false, updatable = false, precision = 24, scale = 6)
    private BigDecimal quantity;

    @Column(name = "event_timestamp", nullable = false, updatable = false)
    private Instant eventTimestamp;

    @Column(name = "ingested_at", nullable = false, updatable = false)
    private Instant ingestedAt;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "payload_hash", nullable = false, updatable = false, length = 64)
    private String payloadHash;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "properties", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> properties;

    @Column(name = "ingestion_status", nullable = false, updatable = false, length = 30)
    private String ingestionStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "late_arrival_status", nullable = false, updatable = false, length = 30)
    private LateArrivalStatus lateArrivalStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "processing_status", nullable = false, length = 30)
    private ProcessingStatus processingStatus;

    @Column(name = "schema_version", nullable = false, updatable = false)
    private int schemaVersion;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected UsageEvent() {
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getMetricId() {
        return metricId;
    }

    public String getMetricCodeSnapshot() {
        return metricCodeSnapshot;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public Instant getEventTimestamp() {
        return eventTimestamp;
    }

    public Instant getIngestedAt() {
        return ingestedAt;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getPayloadHash() {
        return payloadHash;
    }

    public Map<String, Object> getProperties() {
        return properties;
    }

    public LateArrivalStatus getLateArrivalStatus() {
        return lateArrivalStatus;
    }

    public ProcessingStatus getProcessingStatus() {
        return processingStatus;
    }

    public int getSchemaVersion() {
        return schemaVersion;
    }
}

