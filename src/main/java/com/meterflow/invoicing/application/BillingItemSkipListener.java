package com.meterflow.invoicing.application;

import com.meterflow.shared.exception.MeterFlowException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.listener.SkipListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Isolates single-customer billing failures cleanly in {@code billing_run_items}
 * without aborting healthy customers in the same partition or run.
 */
@Component
public class BillingItemSkipListener implements SkipListener<UUID, BillingWorkerProcessor.ProcessedBillingItem> {

    private static final Logger log = LoggerFactory.getLogger(BillingItemSkipListener.class);

    private final BillingItemStatusRecorder statusRecorder;

    public BillingItemSkipListener(BillingItemStatusRecorder statusRecorder) {
        this.statusRecorder = statusRecorder;
    }

    @Override
    public void onSkipInProcess(UUID itemId, Throwable t) {
        recordSkip(itemId, t);
    }

    @Override
    public void onSkipInWrite(BillingWorkerProcessor.ProcessedBillingItem item, Throwable t) {
        if (item != null) {
            recordSkip(item.itemId(), t);
        }
    }

    private void recordSkip(UUID itemId, Throwable t) {
        String code = t instanceof MeterFlowException mf ? mf.getErrorCode().code() : t.getClass().getSimpleName();
        log.warn("Skipped failed billingRunItemId={} errorCode={} message={}", itemId, code, t.getMessage());
        statusRecorder.markItemFailedRequiresNew(itemId, code, t.getMessage());
    }
}
