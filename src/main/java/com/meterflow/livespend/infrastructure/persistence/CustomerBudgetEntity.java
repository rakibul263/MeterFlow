package com.meterflow.livespend.infrastructure.persistence;

import com.meterflow.livespend.api.BudgetPeriodType;
import com.meterflow.livespend.api.BudgetScope;
import com.meterflow.livespend.api.BudgetStatus;
import com.meterflow.shared.domain.CurrencyCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "customer_budgets")
public class CustomerBudgetEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "subscription_id", updatable = false)
    private UUID subscriptionId;

    @Column(name = "metric_id", updatable = false)
    private UUID metricId;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope", nullable = false, updatable = false, length = 20)
    private BudgetScope scope;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "budget_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal budgetAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private CurrencyCode currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "period_type", nullable = false, updatable = false, length = 30)
    private BudgetPeriodType periodType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "thresholds_json", nullable = false, columnDefinition = "jsonb")
    private List<Integer> thresholds;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private BudgetStatus status;

    @Column(name = "idempotency_key", updatable = false, length = 128)
    private String idempotencyKey;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deactivated_at")
    private Instant deactivatedAt;

    protected CustomerBudgetEntity() {
    }

    public CustomerBudgetEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID subscriptionId,
            UUID metricId,
            BudgetScope scope,
            String name,
            BigDecimal budgetAmount,
            CurrencyCode currency,
            BudgetPeriodType periodType,
            List<Integer> thresholds,
            String idempotencyKey,
            Instant now
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.subscriptionId = subscriptionId;
        this.metricId = metricId;
        this.scope = scope;
        this.name = name;
        this.budgetAmount = budgetAmount;
        this.currency = currency;
        this.periodType = periodType;
        this.thresholds = thresholds;
        this.active = true;
        this.status = BudgetStatus.ACTIVE;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void updateConfiguration(String name, BigDecimal budgetAmount, List<Integer> thresholds, Boolean activeFlag, Instant now) {
        if (name != null && !name.isBlank()) {
            this.name = name.trim();
        }
        if (budgetAmount != null) {
            this.budgetAmount = budgetAmount;
        }
        if (thresholds != null) {
            this.thresholds = thresholds;
        }
        if (activeFlag != null) {
            if (activeFlag) {
                this.active = true;
                this.status = BudgetStatus.ACTIVE;
                this.deactivatedAt = null;
            } else {
                deactivate(now);
            }
        }
        this.updatedAt = now;
    }

    public void deactivate(Instant now) {
        this.active = false;
        this.status = BudgetStatus.DEACTIVATED;
        if (this.deactivatedAt == null) {
            this.deactivatedAt = now;
        }
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getSubscriptionId() { return subscriptionId; }
    public UUID getMetricId() { return metricId; }
    public BudgetScope getScope() { return scope; }
    public String getName() { return name; }
    public BigDecimal getBudgetAmount() { return budgetAmount; }
    public CurrencyCode getCurrency() { return currency; }
    public BudgetPeriodType getPeriodType() { return periodType; }
    public List<Integer> getThresholds() { return thresholds; }
    public boolean isActive() { return active; }
    public BudgetStatus getStatus() { return status; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getDeactivatedAt() { return deactivatedAt; }
}
