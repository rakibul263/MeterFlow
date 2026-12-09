package com.meterflow.livespend.infrastructure.persistence;

import com.meterflow.livespend.api.AlertDeliveryStatus;
import com.meterflow.shared.domain.CurrencyCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "budget_threshold_alerts")
public class BudgetThresholdAlertEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "budget_id", nullable = false, updatable = false)
    private UUID budgetId;

    @Column(name = "subscription_id", updatable = false)
    private UUID subscriptionId;

    @Column(name = "metric_id", updatable = false)
    private UUID metricId;

    @Column(name = "billing_period_key", nullable = false, updatable = false, length = 80)
    private String billingPeriodKey;

    @Column(name = "period_start", nullable = false, updatable = false)
    private Instant periodStart;

    @Column(name = "period_end", nullable = false, updatable = false)
    private Instant periodEnd;

    @Column(name = "threshold_percent", nullable = false, updatable = false)
    private int thresholdPercent;

    @Column(name = "consumed_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal consumedAmount;

    @Column(name = "budget_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal budgetAmount;

    @Column(name = "consumption_percent", nullable = false, updatable = false, precision = 9, scale = 4)
    private BigDecimal consumptionPercent;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_status", nullable = false, length = 30)
    private AlertDeliveryStatus deliveryStatus;

    @Column(name = "outbox_event_id")
    private UUID outboxEventId;

    @Column(name = "triggered_at", nullable = false, updatable = false)
    private Instant triggeredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected BudgetThresholdAlertEntity() {
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getBudgetId() { return budgetId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public UUID getMetricId() { return metricId; }
    public String getBillingPeriodKey() { return billingPeriodKey; }
    public Instant getPeriodStart() { return periodStart; }
    public Instant getPeriodEnd() { return periodEnd; }
    public int getThresholdPercent() { return thresholdPercent; }
    public BigDecimal getConsumedAmount() { return consumedAmount; }
    public BigDecimal getBudgetAmount() { return budgetAmount; }
    public BigDecimal getConsumptionPercent() { return consumptionPercent; }
    public CurrencyCode getCurrency() { return currency; }
    public AlertDeliveryStatus getDeliveryStatus() { return deliveryStatus; }
    public UUID getOutboxEventId() { return outboxEventId; }
    public Instant getTriggeredAt() { return triggeredAt; }
    public Instant getCreatedAt() { return createdAt; }
}
