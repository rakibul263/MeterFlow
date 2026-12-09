package com.meterflow.credits.application;

import com.meterflow.metering.api.UsageAggregatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Spring Modulith listener reacting to Phase 4 {@link UsageAggregatedEvent} publications
 * to evaluate late-event adjustments on any overlapping finalized historical invoices.
 */
@Component
@ConditionalOnProperty(
        name = "meterflow.credits.late-adjustment-auto-detect-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class LateEventUsageAggregatedListener {

    private static final Logger log = LoggerFactory.getLogger(LateEventUsageAggregatedListener.class);

    private final LateEventAdjustmentService lateEventAdjustmentService;

    public LateEventUsageAggregatedListener(LateEventAdjustmentService lateEventAdjustmentService) {
        this.lateEventAdjustmentService = lateEventAdjustmentService;
    }

    @ApplicationModuleListener
    public void onUsageAggregated(UsageAggregatedEvent event) {
        try {
            lateEventAdjustmentService.detectForCustomerWindow(
                    event.organizationId(),
                    event.customerId(),
                    event.windowStart(),
                    event.windowEnd()
            );
        } catch (Exception ex) {
            log.warn("Late-event adjustment evaluation failed for customerId={} orgId={}: {}",
                    event.customerId(), event.organizationId(), ex.getMessage());
        }
    }
}
