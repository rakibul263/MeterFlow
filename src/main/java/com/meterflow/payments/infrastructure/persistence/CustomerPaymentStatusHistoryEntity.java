package com.meterflow.payments.infrastructure.persistence;

import com.meterflow.payments.api.AccountStatusTriggerType;
import com.meterflow.payments.api.CustomerPaymentAccountStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "customer_payment_status_history")
public class CustomerPaymentStatusHistoryEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "customer_payment_account_id", nullable = false, updatable = false)
    private UUID customerPaymentAccountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", updatable = false, length = 20)
    private CustomerPaymentAccountStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, updatable = false, length = 20)
    private CustomerPaymentAccountStatus toStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", nullable = false, updatable = false, length = 40)
    private AccountStatusTriggerType triggerType;

    @Column(name = "payment_id", updatable = false)
    private UUID paymentId;

    @Column(name = "dunning_record_id", updatable = false)
    private UUID dunningRecordId;

    @Column(name = "reason", updatable = false, length = 500)
    private String reason;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "actor_identity", nullable = false, updatable = false, length = 120)
    private String actorIdentity;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CustomerPaymentStatusHistoryEntity() {
    }

    public CustomerPaymentStatusHistoryEntity(
            UUID id,
            UUID organizationId,
            UUID customerId,
            UUID customerPaymentAccountId,
            CustomerPaymentAccountStatus fromStatus,
            CustomerPaymentAccountStatus toStatus,
            AccountStatusTriggerType triggerType,
            UUID paymentId,
            UUID dunningRecordId,
            String reason,
            UUID actorUserId,
            String actorIdentity,
            Instant createdAt
    ) {
        this.id = id;
        this.organizationId = organizationId;
        this.customerId = customerId;
        this.customerPaymentAccountId = customerPaymentAccountId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.triggerType = triggerType;
        this.paymentId = paymentId;
        this.dunningRecordId = dunningRecordId;
        this.reason = reason;
        this.actorUserId = actorUserId;
        this.actorIdentity = actorIdentity;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public UUID getCustomerId() { return customerId; }
    public UUID getCustomerPaymentAccountId() { return customerPaymentAccountId; }
    public CustomerPaymentAccountStatus getFromStatus() { return fromStatus; }
    public CustomerPaymentAccountStatus getToStatus() { return toStatus; }
    public AccountStatusTriggerType getTriggerType() { return triggerType; }
    public UUID getPaymentId() { return paymentId; }
    public UUID getDunningRecordId() { return dunningRecordId; }
    public String getReason() { return reason; }
    public UUID getActorUserId() { return actorUserId; }
    public String getActorIdentity() { return actorIdentity; }
    public Instant getCreatedAt() { return createdAt; }
}
