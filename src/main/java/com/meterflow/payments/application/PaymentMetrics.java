package com.meterflow.payments.application;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

@Component
public class PaymentMetrics {

    private final Counter initiatedCounter;
    private final Counter succeededCounter;
    private final Counter failedCounter;
    private final Counter requiresReviewCounter;
    private final Counter dunningStartedCounter;
    private final Counter dunningRetryExecutedCounter;
    private final Counter dunningRecoveredCounter;
    private final Counter dunningSuspendedCounter;
    private final Counter accountReactivatedCounter;
    private final Timer executionTimer;

    public PaymentMetrics(MeterRegistry meterRegistry) {
        this.initiatedCounter = Counter.builder("meterflow.payment.initiated")
                .description("Total payment attempts initiated against finalized invoices")
                .register(meterRegistry);
        this.succeededCounter = Counter.builder("meterflow.payment.succeeded")
                .description("Total payments settled cleanly via provider or review approval")
                .register(meterRegistry);
        this.failedCounter = Counter.builder("meterflow.payment.failed")
                .description("Total failed payment execution attempts")
                .register(meterRegistry);
        this.requiresReviewCounter = Counter.builder("meterflow.payment.requires_review")
                .description("Total uncertain payment outcomes requiring manual reconciliation")
                .register(meterRegistry);
        this.dunningStartedCounter = Counter.builder("meterflow.dunning.started")
                .description("Total dunning lifecycles started due to payment failure")
                .register(meterRegistry);
        this.dunningRetryExecutedCounter = Counter.builder("meterflow.dunning.retry.executed")
                .description("Total scheduled dunning retries executed")
                .register(meterRegistry);
        this.dunningRecoveredCounter = Counter.builder("meterflow.dunning.recovered")
                .description("Total dunning workflows recovered via payment or credit settlement")
                .register(meterRegistry);
        this.dunningSuspendedCounter = Counter.builder("meterflow.dunning.suspended")
                .description("Total accounts suspended after Day 7 dunning retry exhaustion")
                .register(meterRegistry);
        this.accountReactivatedCounter = Counter.builder("meterflow.account.reactivated")
                .description("Total customer payment accounts reactivated to ACTIVE standing")
                .register(meterRegistry);
        this.executionTimer = Timer.builder("meterflow.payment.execution.duration")
                .description("Duration of end-to-end payment execution")
                .register(meterRegistry);
    }

    public Timer.Sample startSample() {
        return Timer.start();
    }

    public void stopExecutionTimer(Timer.Sample sample) {
        if (sample != null) {
            sample.stop(executionTimer);
        }
    }

    public void recordInitiated() { initiatedCounter.increment(); }
    public void recordSucceeded() { succeededCounter.increment(); }
    public void recordFailed() { failedCounter.increment(); }
    public void recordRequiresReview() { requiresReviewCounter.increment(); }
    public void recordDunningStarted() { dunningStartedCounter.increment(); }
    public void recordDunningRetryExecuted() { dunningRetryExecutedCounter.increment(); }
    public void recordDunningRecovered() { dunningRecoveredCounter.increment(); }
    public void recordDunningSuspended() { dunningSuspendedCounter.increment(); }
    public void recordAccountReactivated() { accountReactivatedCounter.increment(); }
}
