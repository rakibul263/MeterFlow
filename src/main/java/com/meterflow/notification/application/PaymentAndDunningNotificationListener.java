package com.meterflow.notification.application;

import com.meterflow.payments.api.AccountPaymentStatusChangedEvent;
import com.meterflow.payments.api.DunningEscalatedEvent;
import com.meterflow.payments.api.DunningResolvedEvent;
import com.meterflow.payments.api.DunningRetryExecutedEvent;
import com.meterflow.payments.api.DunningRetryScheduledEvent;
import com.meterflow.payments.api.PaymentFailedEvent;
import com.meterflow.payments.api.PaymentSucceededEvent;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Consumes payment and dunning lifecycle events emitted by {@code payments::api}
 * to persist idempotent customer/operator notifications at every dunning stage.
 */
@Component
public class PaymentAndDunningNotificationListener {

    private final NotificationService notificationService;

    public PaymentAndDunningNotificationListener(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @ApplicationModuleListener
    public void onPaymentSucceeded(PaymentSucceededEvent event) {
        notificationService.recordPaymentSucceeded(event);
    }

    @ApplicationModuleListener
    public void onPaymentFailed(PaymentFailedEvent event) {
        notificationService.recordPaymentFailed(event);
    }

    @ApplicationModuleListener
    public void onDunningRetryScheduled(DunningRetryScheduledEvent event) {
        notificationService.recordDunningRetryScheduled(event);
    }

    @ApplicationModuleListener
    public void onDunningRetryExecuted(DunningRetryExecutedEvent event) {
        notificationService.recordDunningRetryExecuted(event);
    }

    @ApplicationModuleListener
    public void onDunningEscalated(DunningEscalatedEvent event) {
        notificationService.recordDunningEscalated(event);
    }

    @ApplicationModuleListener
    public void onDunningResolved(DunningResolvedEvent event) {
        notificationService.recordDunningResolved(event);
    }

    @ApplicationModuleListener
    public void onAccountPaymentStatusChanged(AccountPaymentStatusChangedEvent event) {
        notificationService.recordAccountStatusChanged(event);
    }
}
