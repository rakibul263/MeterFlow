package com.meterflow.livespend.application;

import com.meterflow.credits.api.CreditAppliedToInvoiceEvent;
import com.meterflow.credits.api.CreditExpiredEvent;
import com.meterflow.credits.api.CreditGrantedEvent;
import com.meterflow.credits.api.CreditNoteFinalizedEvent;
import com.meterflow.credits.api.CreditReversedEvent;
import com.meterflow.invoicing.api.InvoiceFinalizedEvent;
import com.meterflow.invoicing.api.TaxRuleChangedEvent;
import com.meterflow.livespend.api.BudgetUpdatedEvent;
import com.meterflow.metering.api.UsageAggregatedEvent;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.subscription.api.SubscriptionChangedEvent;
import com.meterflow.subscription.api.SubscriptionCreatedEvent;
import com.meterflow.subscription.api.SubscriptionPeriodClosedEvent;
import com.meterflow.subscription.api.SubscriptionQueryApi;
import com.meterflow.subscription.api.SubscriptionResponse;
import com.meterflow.subscription.api.SubscriptionStatus;
import com.meterflow.subscription.api.TrialConvertedEvent;
import com.meterflow.subscription.api.TrialExpiredEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/**
 * Spring Modulith domain listeners synchronizing live spend cache invalidations,
 * durable dirty markers, and optional immediate post-commit estimate recalculation
 * across upstream usage, subscription, pricing, tax, and credit events.
 */
@Component
public class LiveSpendEventListeners {

    private static final Logger log = LoggerFactory.getLogger(LiveSpendEventListeners.class);
    private static final Set<SubscriptionStatus> REFRESHABLE_STATUSES = Set.of(
            SubscriptionStatus.ACTIVE,
            SubscriptionStatus.TRIALING,
            SubscriptionStatus.PAST_DUE
    );

    private final LiveSpendCalculationExecutor calculationExecutor;
    private final SubscriptionQueryApi subscriptionQueryApi;
    private final MeterFlowLiveSpendProperties properties;
    private final LiveSpendMetrics metrics;

    public LiveSpendEventListeners(
            LiveSpendCalculationExecutor calculationExecutor,
            SubscriptionQueryApi subscriptionQueryApi,
            MeterFlowLiveSpendProperties properties,
            LiveSpendMetrics metrics
    ) {
        this.calculationExecutor = calculationExecutor;
        this.subscriptionQueryApi = subscriptionQueryApi;
        this.properties = properties;
        this.metrics = metrics;
    }

    @ApplicationModuleListener
    public void onUsageAggregated(UsageAggregatedEvent event) {
        // Guard against recursive recomputeWindow loops on CUSTOM or initial zero-event rows
        if (event.granularity() == WindowGranularity.CUSTOM
                || (event.eventCount() == 0 && event.resultRevision() <= 1)) {
            return;
        }
        boolean triggerInline = properties.inlineEventRefreshEnabled()
                && event.granularity() != WindowGranularity.DAILY;
        handleCustomerChange(event.organizationId(), event.customerId(), null, triggerInline);
    }

    @ApplicationModuleListener
    public void onSubscriptionCreated(SubscriptionCreatedEvent event) {
        handleCustomerChange(event.organizationId(), event.customerId(), event.subscriptionId(),
                properties.inlineEventRefreshEnabled());
    }

    @ApplicationModuleListener
    public void onSubscriptionChanged(SubscriptionChangedEvent event) {
        subscriptionQueryApi.findSubscription(event.organizationId(), event.subscriptionId())
                .ifPresent(sub -> handleCustomerChange(
                        event.organizationId(), sub.customerId(), sub.id(), properties.inlineEventRefreshEnabled()));
    }

    @ApplicationModuleListener
    public void onPeriodClosed(SubscriptionPeriodClosedEvent event) {
        handleCustomerChange(event.organizationId(), event.customerId(), event.subscriptionId(),
                properties.inlineEventRefreshEnabled());
    }

    @ApplicationModuleListener
    public void onTrialConverted(TrialConvertedEvent event) {
        handleCustomerChange(event.organizationId(), event.customerId(), event.subscriptionId(),
                properties.inlineEventRefreshEnabled());
    }

    @ApplicationModuleListener
    public void onTrialExpired(TrialExpiredEvent event) {
        handleCustomerChange(event.organizationId(), event.customerId(), event.subscriptionId(), false);
    }

    @ApplicationModuleListener
    public void onCreditGranted(CreditGrantedEvent event) {
        handleCustomerChange(event.organizationId(), event.customerId(), null, properties.inlineEventRefreshEnabled());
    }

    @ApplicationModuleListener
    public void onCreditApplied(CreditAppliedToInvoiceEvent event) {
        handleCustomerChange(event.organizationId(), event.customerId(), null, properties.inlineEventRefreshEnabled());
    }

    @ApplicationModuleListener
    public void onCreditExpired(CreditExpiredEvent event) {
        handleCustomerChange(event.organizationId(), event.customerId(), null, properties.inlineEventRefreshEnabled());
    }

    @ApplicationModuleListener
    public void onCreditNoteFinalized(CreditNoteFinalizedEvent event) {
        handleCustomerChange(event.organizationId(), event.customerId(), null, properties.inlineEventRefreshEnabled());
    }

    @ApplicationModuleListener
    public void onCreditReversed(CreditReversedEvent event) {
        handleCustomerChange(event.organizationId(), event.customerId(), null, properties.inlineEventRefreshEnabled());
    }

    @ApplicationModuleListener
    public void onInvoiceFinalized(InvoiceFinalizedEvent event) {
        handleCustomerChange(event.organizationId(), event.customerId(), event.subscriptionId(), false);
    }

    @ApplicationModuleListener
    public void onTaxRuleChanged(TaxRuleChangedEvent event) {
        try {
            calculationExecutor.markDirtyAndEvict(event.organizationId(), null, null);
        } catch (Exception ex) {
            metrics.recordRefreshFailure();
            log.warn("Failed invalidating estimates on tax rule change orgId={}: {}",
                    event.organizationId(), ex.getMessage());
        }
    }

    @ApplicationModuleListener
    public void onBudgetUpdated(BudgetUpdatedEvent event) {
        handleCustomerChange(event.organizationId(), event.customerId(), event.subscriptionId(),
                properties.inlineEventRefreshEnabled());
    }

    private void handleCustomerChange(
            UUID organizationId,
            UUID customerId,
            UUID subscriptionId,
            boolean recalculateInline
    ) {
        try {
            calculationExecutor.markDirtyAndEvict(organizationId, customerId, subscriptionId);
            if (!recalculateInline || customerId == null) {
                return;
            }
            for (SubscriptionResponse sub : subscriptionQueryApi.findCustomerSubscriptions(organizationId, customerId)) {
                if (subscriptionId != null && !subscriptionId.equals(sub.id())) {
                    continue;
                }
                if (!REFRESHABLE_STATUSES.contains(sub.status())) {
                    continue;
                }
                subscriptionQueryApi.findOpenPeriod(organizationId, sub.id())
                        .ifPresent(period -> calculationExecutor.computeAndPersist(sub, period));
            }
        } catch (Exception ex) {
            metrics.recordRefreshFailure();
            log.warn("Event-driven live spend refresh failed orgId={} customerId={}: {}",
                    organizationId, customerId, ex.getMessage());
        }
    }
}
