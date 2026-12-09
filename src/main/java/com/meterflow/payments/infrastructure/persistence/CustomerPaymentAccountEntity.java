package com.meterflow.payments.infrastructure.persistence;

import com.meterflow.payments.api.CustomerPaymentAccountStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "customer_payment_accounts")
public class CustomerPaymentAccountEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 20)
    private CustomerPaymentAccountStatus paymentStatus;

    @Column(name = "active_dunning_count", nullable = false)
    private int activeDunningCount;

    @Column(name = "manual_suspension_hold", nullable = false)
    private boolean manualSuspensionHold;

    @Column(name = "suspension_reason", length = 500)
    private String suspensionReason;

    @Column(name = "past_due_since")
    private Instant pastDueSince;

    @Column(name = "suspended_at")
    private Instant suspendedAt;

    @Column(name = "reactivated_at")
    private Instant reactivatedAt;

    @Column(name = "last_payment_failure_at")
    private Instant lastPaymentFailureAt;

    @Column(name = "last_payment_succeeded_at")
    private Instant lastPaymentSucceededAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CustomerPaymentAccountEntity() {
    }

    public CustomerPaymentAccountEntity(UUID id, UUID organizationId, UUID customerId, Instant now) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.paymentStatus = CustomerPaymentAccountStatus.ACTIVE;
        this.activeDunningCount = 0;
        this.manualSuspensionHold = false;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public CustomerPaymentAccountStatus getPaymentStatus() { return paymentStatus; }
    public int getActiveDunningCount() { return activeDunningCount; }
    public boolean isManualSuspensionHold() { return manualSuspensionHold; }
    public String getSuspensionReason() { return suspensionReason; }
    public Instant getPastDueSince() { return pastDueSince; }
    public Instant getSuspendedAt() { return suspendedAt; }
    public Instant getReactivatedAt() { return reactivatedAt; }
    public Instant getLastPaymentFailureAt() { return lastPaymentFailureAt; }
    public Instant getLastPaymentSucceededAt() { return lastPaymentSucceededAt; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void updateStanding(
            CustomerPaymentAccountStatus newStatus,
            int openDunningCount,
            boolean manualHold,
            String reason,
            Instant now
    ) {
        CustomerPaymentAccountStatus previous = this.paymentStatus;
        this.paymentStatus = newStatus;
        this.activeDunningCount = Math.max(0, openDunningCount);
        this.manualSuspensionHold = manualHold;

        if (newStatus == CustomerPaymentAccountStatus.PAST_DUE) {
            if (this.pastDueSince == null) {
                this.pastDueSince = now;
            }
            if (previous == CustomerPaymentAccountStatus.SUSPENDED) {
                this.suspendedAt = null;
            }
            this.suspensionReason = reason;
        } else if (newStatus == CustomerPaymentAccountStatus.SUSPENDED) {
            if (this.suspendedAt == null) {
                this.suspendedAt = now;
            }
            this.suspensionReason = reason;
        } else {
            this.pastDueSince = null;
            this.suspendedAt = null;
            this.suspensionReason = null;
            if (previous != CustomerPaymentAccountStatus.ACTIVE) {
                this.reactivatedAt = now;
            }
        }
        this.updatedAt = now;
    }

    public void recordPaymentFailure(Instant now) {
        this.lastPaymentFailureAt = now;
        this.updatedAt = now;
    }

    public void recordPaymentSuccess(Instant now) {
        this.lastPaymentSucceededAt = now;
        this.updatedAt = now;
    }
}
