package com.meterflow.invoicing.application;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

/**
 * Bounded-cardinality Micrometer metrics tracking Spring Batch billing runs,
 * customer/subscription invoice generation, finalization, retries, and tax errors.
 */
@Component
public class BillingMetrics {

    private final MeterRegistry registry;
    private final Counter runsStarted;
    private final Counter runsCompleted;
    private final Counter runsFailed;
    private final Counter subscriptionsProcessed;
    private final Counter subscriptionsFailed;
    private final Counter draftInvoicesCreated;
    private final Counter invoicesFinalized;
    private final Counter invoiceFinalizationFailures;
    private final Counter batchRetries;
    private final Counter taxFailures;
    private final Timer runDuration;
    private final Timer invoiceCalculationDuration;

    public BillingMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.runsStarted = Counter.builder("meterflow.billing.runs.started")
                .description("Count of billing runs started")
                .register(registry);
        this.runsCompleted = Counter.builder("meterflow.billing.runs.completed")
                .description("Count of billing runs completed")
                .register(registry);
        this.runsFailed = Counter.builder("meterflow.billing.runs.failed")
                .description("Count of billing runs failed")
                .register(registry);
        this.subscriptionsProcessed = Counter.builder("meterflow.billing.subscriptions.processed")
                .description("Count of subscriptions processed successfully in billing runs")
                .register(registry);
        this.subscriptionsFailed = Counter.builder("meterflow.billing.subscriptions.failed")
                .description("Count of subscription billing items failed")
                .register(registry);
        this.draftInvoicesCreated = Counter.builder("meterflow.billing.invoices.draft_created")
                .description("Count of draft invoices created or recalculated")
                .register(registry);
        this.invoicesFinalized = Counter.builder("meterflow.billing.invoices.finalized")
                .description("Count of invoices finalized")
                .register(registry);
        this.invoiceFinalizationFailures = Counter.builder("meterflow.billing.invoices.finalization_failed")
                .description("Count of invoice finalization failures")
                .register(registry);
        this.batchRetries = Counter.builder("meterflow.billing.batch.retry")
                .description("Count of billing run retry executions")
                .register(registry);
        this.taxFailures = Counter.builder("meterflow.billing.tax.failures")
                .description("Count of tax rule evaluation failures")
                .register(registry);
        this.runDuration = Timer.builder("meterflow.billing.run.duration")
                .description("End-to-end Spring Batch billing run latency")
                .register(registry);
        this.invoiceCalculationDuration = Timer.builder("meterflow.billing.invoice.calculation.duration")
                .description("Per-subscription invoice draft calculation latency")
                .register(registry);
    }

    public Timer.Sample startSample() { return Timer.start(registry); }
    public void stopRunTimer(Timer.Sample sample) { sample.stop(runDuration); }
    public void stopInvoiceTimer(Timer.Sample sample) { sample.stop(invoiceCalculationDuration); }

    public void recordRunStarted() { runsStarted.increment(); }
    public void recordRunCompleted() { runsCompleted.increment(); }
    public void recordRunFailed() { runsFailed.increment(); }
    public void recordSubscriptionProcessed() { subscriptionsProcessed.increment(); }
    public void recordSubscriptionFailed() { subscriptionsFailed.increment(); }
    public void recordDraftCreated() { draftInvoicesCreated.increment(); }
    public void recordInvoiceFinalized() { invoicesFinalized.increment(); }
    public void recordFinalizationFailed() { invoiceFinalizationFailures.increment(); }
    public void recordBatchRetry() { batchRetries.increment(); }
    public void recordTaxFailure() { taxFailures.increment(); }
}
