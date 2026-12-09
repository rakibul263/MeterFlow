package com.meterflow.notification.application;

import com.meterflow.livespend.api.BudgetThresholdReachedEvent;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Consumes {@link BudgetThresholdReachedEvent} via Spring Modulith's durable event log
 * to create deduplicated in-app notifications without bypassing module boundaries.
 */
@Component
public class BudgetThresholdNotificationListener {

    private final NotificationService notificationService;

    public BudgetThresholdNotificationListener(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @ApplicationModuleListener
    public void onBudgetThresholdReached(BudgetThresholdReachedEvent event) {
        notificationService.recordBudgetThresholdAlert(event);
    }
}
