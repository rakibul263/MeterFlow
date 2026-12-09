package com.meterflow.notification.application;

import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.livespend.api.BudgetThresholdReachedEvent;
import com.meterflow.payments.api.AccountPaymentStatusChangedEvent;
import com.meterflow.payments.api.DunningEscalatedEvent;
import com.meterflow.payments.api.DunningResolvedEvent;
import com.meterflow.payments.api.DunningRetryExecutedEvent;
import com.meterflow.payments.api.DunningRetryScheduledEvent;
import com.meterflow.payments.api.PaymentFailedEvent;
import com.meterflow.payments.api.PaymentSucceededEvent;
import com.meterflow.notification.api.NotificationQueryApi;
import com.meterflow.notification.api.NotificationResponse;
import com.meterflow.notification.domain.NotificationErrorCode;
import com.meterflow.notification.domain.NotificationException;
import com.meterflow.notification.infrastructure.persistence.JdbcNotificationInsertHelper;
import com.meterflow.notification.infrastructure.persistence.NotificationEntity;
import com.meterflow.notification.infrastructure.persistence.NotificationJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.PagedResponse;
import com.meterflow.shared.api.UuidV7Generator;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Persists deduplicated in-app notifications from domain events and exposes
 * tenant-scoped read and acknowledgement endpoints without sending external emails or webhooks.
 */
@Service
public class NotificationService implements NotificationQueryApi {

    private final NotificationJpaRepository notificationRepository;
    private final JdbcNotificationInsertHelper insertHelper;
    private final NotificationOrganizationContextResolver contextResolver;
    private final ClockProvider clockProvider;

    public NotificationService(
            NotificationJpaRepository notificationRepository,
            JdbcNotificationInsertHelper insertHelper,
            NotificationOrganizationContextResolver contextResolver,
            ClockProvider clockProvider
    ) {
        this.notificationRepository = notificationRepository;
        this.insertHelper = insertHelper;
        this.contextResolver = contextResolver;
        this.clockProvider = clockProvider;
    }

    @Transactional
    public void recordBudgetThresholdAlert(BudgetThresholdReachedEvent event) {
        String title = "Budget threshold " + event.thresholdPercent() + "% reached (" + event.budgetName() + ")";
        String message = "Estimated pre-tax spend reached "
                + event.consumptionPercentage().stripTrailingZeros().toPlainString() + "% ("
                + event.consumedAmount().toPlainString() + " / " + event.budgetAmount().toPlainString() + " "
                + event.currency().name() + ") for period " + event.billingPeriodKey() + ".";

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("alertId", event.alertId().toString());
        payload.put("budgetId", event.budgetId().toString());
        payload.put("budgetName", event.budgetName());
        payload.put("scope", event.scope().name());
        if (event.subscriptionId() != null) {
            payload.put("subscriptionId", event.subscriptionId().toString());
        }
        if (event.metricId() != null) {
            payload.put("metricId", event.metricId().toString());
        }
        payload.put("billingPeriodKey", event.billingPeriodKey());
        payload.put("thresholdPercent", event.thresholdPercent());
        payload.put("consumedAmount", event.consumedAmount().toPlainString());
        payload.put("budgetAmount", event.budgetAmount().toPlainString());
        payload.put("consumptionPercentage", event.consumptionPercentage().toPlainString());
        payload.put("currency", event.currency().name());
        payload.put("triggeredAt", event.triggeredAt().toString());

        insertHelper.tryInsertInAppNotification(
                UuidV7Generator.next(),
                event.organizationId(),
                event.customerId(),
                event.alertId(),
                "BUDGET_THRESHOLD_REACHED",
                title,
                message,
                payload,
                clockProvider.now()
        );
    }

    @Transactional
    public void recordPaymentSucceeded(PaymentSucceededEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("paymentId", event.paymentId().toString());
        payload.put("invoiceId", event.invoiceId().toString());
        payload.put("amountPaid", event.amountPaid().toPlainString());
        payload.put("remainingBalance", event.remainingInvoiceBalance().toPlainString());
        payload.put("currency", event.currency().name());
        if (event.providerReference() != null) {
            payload.put("providerReference", event.providerReference());
        }
        String title = "Payment received (" + event.amountPaid().toPlainString() + " " + event.currency().name() + ")";
        String message = "Payment of " + event.amountPaid().toPlainString() + " " + event.currency().name()
                + " succeeded for invoice " + event.invoiceId() + ". Remaining balance: "
                + event.remainingInvoiceBalance().toPlainString() + " " + event.currency().name() + ".";
        insertPaymentNotification(
                event.organizationId(), event.customerId(), event.eventId(),
                "PAYMENT_SUCCEEDED", title, message, payload);
    }

    @Transactional
    public void recordPaymentFailed(PaymentFailedEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("paymentId", event.paymentId().toString());
        payload.put("invoiceId", event.invoiceId().toString());
        payload.put("amountAttempted", event.amountAttempted().toPlainString());
        payload.put("currency", event.currency().name());
        payload.put("attemptNumber", event.attemptNumber());
        if (event.retryDayOffset() != null) {
            payload.put("retryDayOffset", event.retryDayOffset());
        }
        if (event.failureCode() != null) {
            payload.put("failureCode", event.failureCode());
        }
        String stage = event.retryDayOffset() != null
                ? "Day " + event.retryDayOffset() + " retry "
                : "";
        String title = "Payment " + stage + "failed (" + event.amountAttempted().toPlainString()
                + " " + event.currency().name() + ")";
        String message = "Payment " + stage + "attempt #" + event.attemptNumber() + " for invoice "
                + event.invoiceId() + " failed (" + event.failureCode() + "): " + event.failureReason();
        insertPaymentNotification(
                event.organizationId(), event.customerId(), event.eventId(),
                "PAYMENT_FAILED", title, message, payload);
    }

    @Transactional
    public void recordDunningRetryScheduled(DunningRetryScheduledEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("dunningRecordId", event.dunningRecordId().toString());
        payload.put("invoiceId", event.invoiceId().toString());
        payload.put("dueAmount", event.dueAmount().toPlainString());
        payload.put("currency", event.currency().name());
        payload.put("nextRetryAt", event.nextRetryAt().toString());
        payload.put("scheduledRetryInstants", event.scheduledRetryInstants().stream().map(Instant::toString).toList());
        String title = "Dunning retry schedule created (Day 1, 3, 7)";
        String message = "Automatic payment retries scheduled for overdue invoice " + event.invoiceId()
                + " (" + event.dueAmount().toPlainString() + " " + event.currency().name()
                + "). Next attempt scheduled at " + event.nextRetryAt() + ".";
        insertPaymentNotification(
                event.organizationId(), event.customerId(), event.eventId(),
                "DUNNING_RETRY_SCHEDULED", title, message, payload);
    }

    @Transactional
    public void recordDunningRetryExecuted(DunningRetryExecutedEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("dunningRecordId", event.dunningRecordId().toString());
        payload.put("retryId", event.retryId().toString());
        payload.put("invoiceId", event.invoiceId().toString());
        payload.put("retryDayOffset", event.retryDayOffset());
        payload.put("succeeded", event.succeeded());
        payload.put("outcomeCode", event.outcomeCode());
        String title = "Day " + event.retryDayOffset() + " dunning retry "
                + (event.succeeded() ? "succeeded" : "failed");
        String message = "Scheduled Day " + event.retryDayOffset() + " retry for invoice " + event.invoiceId()
                + " completed with outcome " + event.outcomeCode() + ".";
        insertPaymentNotification(
                event.organizationId(), event.customerId(), event.eventId(),
                "DUNNING_RETRY_EXECUTED", title, message, payload);
    }

    @Transactional
    public void recordDunningEscalated(DunningEscalatedEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("dunningRecordId", event.dunningRecordId().toString());
        payload.put("invoiceId", event.invoiceId().toString());
        payload.put("toState", event.toState().name());
        payload.put("remainingDueAmount", event.remainingDueAmount().toPlainString());
        payload.put("currency", event.currency().name());
        String title = "Dunning escalated to " + event.toState().name();
        String message = "Invoice " + event.invoiceId() + " dunning transitioned to " + event.toState().name()
                + " (" + event.remainingDueAmount().toPlainString() + " " + event.currency().name() + "): "
                + event.reason();
        insertPaymentNotification(
                event.organizationId(), event.customerId(), event.eventId(),
                "DUNNING_ESCALATED", title, message, payload);
    }

    @Transactional
    public void recordDunningResolved(DunningResolvedEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("dunningRecordId", event.dunningRecordId().toString());
        payload.put("invoiceId", event.invoiceId().toString());
        payload.put("toState", event.toState().name());
        payload.put("resolutionReason", event.resolutionReason());
        String title = "Dunning resolved (" + event.toState().name() + ")";
        String message = "Dunning for invoice " + event.invoiceId() + " resolved as " + event.toState().name()
                + ": " + event.resolutionReason();
        insertPaymentNotification(
                event.organizationId(), event.customerId(), event.eventId(),
                "DUNNING_RESOLVED", title, message, payload);
    }

    @Transactional
    public void recordAccountStatusChanged(AccountPaymentStatusChangedEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("fromStatus", event.fromStatus() != null ? event.fromStatus().name() : null);
        payload.put("toStatus", event.toStatus().name());
        payload.put("triggerType", event.triggerType().name());
        if (event.reason() != null) {
            payload.put("reason", event.reason());
        }
        String title = "Customer payment status changed to " + event.toStatus().name();
        String message = "Customer " + event.customerId() + " payment standing transitioned from "
                + event.fromStatus() + " to " + event.toStatus() + " (" + event.triggerType().name() + ").";
        insertPaymentNotification(
                event.organizationId(), event.customerId(), event.eventId(),
                "ACCOUNT_PAYMENT_STATUS_CHANGED", title, message, payload);
    }

    private void insertPaymentNotification(
            UUID organizationId,
            UUID customerId,
            UUID sourceEventId,
            String eventType,
            String title,
            String message,
            Map<String, Object> payload
    ) {
        String truncatedTitle = title.length() > 195 ? title.substring(0, 195) : title;
        insertHelper.tryInsertInAppNotification(
                UuidV7Generator.next(),
                organizationId,
                customerId,
                sourceEventId,
                eventType,
                truncatedTitle,
                message,
                payload,
                clockProvider.now()
        );
    }

    @Transactional(readOnly = true)
    public PagedResponse<NotificationResponse> listCustomerNotifications(
            String orgHeader,
            UUID customerId,
            String status,
            int page,
            int size
    ) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        Page<NotificationEntity> rows = notificationRepository.searchNotifications(
                tenant.organizationId(), customerId, status, pageable);
        return PagedResponse.from(rows.map(NotificationService::toResponse));
    }

    @Transactional
    public NotificationResponse markAsRead(String orgHeader, UUID notificationId) {
        var tenant = contextResolver.resolveAndAuthorize(orgHeader, OrganizationPermission.ORG_READ);
        NotificationEntity entity = notificationRepository.findByIdAndOrganizationId(notificationId, tenant.organizationId())
                .orElseThrow(() -> new NotificationException(
                        NotificationErrorCode.NOTIFICATION_NOT_FOUND,
                        "Notification not found."
                ));
        entity.markRead(clockProvider.now());
        notificationRepository.saveAndFlush(entity);
        return toResponse(entity);
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<NotificationResponse> listOrganizationNotifications(
            UUID organizationId,
            UUID customerId,
            int page,
            int size
    ) {
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100));
        return PagedResponse.from(notificationRepository
                .searchNotifications(organizationId, customerId, null, pageable)
                .map(NotificationService::toResponse));
    }

    @Override
    @Transactional(readOnly = true)
    public long countUnreadNotifications(UUID organizationId, UUID customerId) {
        return notificationRepository.countUnread(organizationId, customerId);
    }

    private static NotificationResponse toResponse(NotificationEntity e) {
        return new NotificationResponse(
                e.getId(),
                e.getOrganizationId(),
                e.getCustomerId(),
                e.getSourceEventId(),
                e.getEventType(),
                e.getChannel(),
                e.getTitle(),
                e.getMessage(),
                e.getPayload(),
                e.getStatus(),
                e.getReadAt(),
                e.getCreatedAt()
        );
    }
}
