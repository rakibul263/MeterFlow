package com.meterflow.livespend.application;

import com.meterflow.livespend.api.BudgetAlertResponse;
import com.meterflow.livespend.api.BudgetResponse;
import com.meterflow.livespend.infrastructure.persistence.BudgetThresholdAlertEntity;
import com.meterflow.livespend.infrastructure.persistence.CustomerBudgetEntity;

/**
 * Pure mapper encapsulating live-spend and budget persistence entities.
 */
final class LiveSpendMapper {

    private LiveSpendMapper() {
    }

    static BudgetResponse toBudgetResponse(CustomerBudgetEntity e) {
        return new BudgetResponse(
                e.getId(),
                e.getOrganizationId(),
                e.getCustomerId(),
                e.getSubscriptionId(),
                e.getMetricId(),
                e.getScope(),
                e.getName(),
                e.getBudgetAmount(),
                e.getCurrency(),
                e.getPeriodType(),
                e.getThresholds(),
                e.isActive(),
                e.getStatus(),
                e.getVersion(),
                e.getCreatedAt(),
                e.getUpdatedAt(),
                e.getDeactivatedAt()
        );
    }

    static BudgetAlertResponse toAlertResponse(BudgetThresholdAlertEntity e) {
        return new BudgetAlertResponse(
                e.getId(),
                e.getOrganizationId(),
                e.getCustomerId(),
                e.getBudgetId(),
                e.getSubscriptionId(),
                e.getMetricId(),
                e.getBillingPeriodKey(),
                e.getPeriodStart(),
                e.getPeriodEnd(),
                e.getThresholdPercent(),
                e.getConsumedAmount(),
                e.getBudgetAmount(),
                e.getConsumptionPercent(),
                e.getCurrency(),
                e.getDeliveryStatus(),
                e.getOutboxEventId(),
                e.getTriggeredAt()
        );
    }
}
