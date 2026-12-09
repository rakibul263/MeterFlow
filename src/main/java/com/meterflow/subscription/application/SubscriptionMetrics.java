package com.meterflow.subscription.application;

import com.meterflow.subscription.api.SubscriptionStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Bounded-cardinality Micrometer metrics tracking subscription lifecycle transitions,
 * proration calculations, trials, renewals, cancellations, and scheduler failures.
 */
@Component
public class SubscriptionMetrics {

    private final MeterRegistry registry;
    private final Counter subscriptionsCreated;
    private final Counter trialConversions;
    private final Counter trialExpirations;
    private final Counter planChanges;
    private final Counter prorationsCalculated;
    private final Counter pauses;
    private final Counter resumes;
    private final Counter cancellations;
    private final Counter scheduledRenewals;
    private final Counter scheduledFailures;
    private final Timer transitionDuration;
    private final AtomicLong activeSubscriptionsGauge = new AtomicLong(0L);

    public SubscriptionMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.subscriptionsCreated = Counter.builder("meterflow.subscription.created")
                .description("Count of subscriptions created")
                .register(registry);
        this.trialConversions = Counter.builder("meterflow.subscription.trial.conversions")
                .description("Count of trials converted to ACTIVE")
                .register(registry);
        this.trialExpirations = Counter.builder("meterflow.subscription.trial.expirations")
                .description("Count of trials expired")
                .register(registry);
        this.planChanges = Counter.builder("meterflow.subscription.plan.changes")
                .description("Count of immediate and scheduled plan changes applied")
                .register(registry);
        this.prorationsCalculated = Counter.builder("meterflow.subscription.prorations.calculated")
                .description("Count of mid-cycle proration adjustments computed")
                .register(registry);
        this.pauses = Counter.builder("meterflow.subscription.pauses")
                .description("Count of subscription pause operations")
                .register(registry);
        this.resumes = Counter.builder("meterflow.subscription.resumes")
                .description("Count of subscription resume operations")
                .register(registry);
        this.cancellations = Counter.builder("meterflow.subscription.cancellations")
                .description("Count of immediate and scheduled subscription cancellations executed")
                .register(registry);
        this.scheduledRenewals = Counter.builder("meterflow.subscription.renewals")
                .description("Count of calendar period renewals executed")
                .register(registry);
        this.scheduledFailures = Counter.builder("meterflow.subscription.scheduler.failures")
                .description("Count of subscription scheduler processing failures")
                .register(registry);
        this.transitionDuration = Timer.builder("meterflow.subscription.transition.duration")
                .description("Latency of subscription lifecycle operations")
                .register(registry);
        Gauge.builder("meterflow.subscription.active", activeSubscriptionsGauge, AtomicLong::get)
                .description("Current count of ACTIVE subscriptions observed by lifecycle processor")
                .register(registry);
    }

    public Timer.Sample startSample() { return Timer.start(registry); }
    public void stopTransitionTimer(Timer.Sample sample) { sample.stop(transitionDuration); }
    public void recordCreated(SubscriptionStatus initialStatus) {
        subscriptionsCreated.increment();
        Counter.builder("meterflow.subscription.created.by_status")
                .tag("initial_status", initialStatus.name())
                .register(registry)
                .increment();
    }
    public void recordTrialConversion() { trialConversions.increment(); }
    public void recordTrialExpiration() { trialExpirations.increment(); }
    public void recordPlanChange() { planChanges.increment(); }
    public void recordProration() { prorationsCalculated.increment(); }
    public void recordPause() { pauses.increment(); }
    public void recordResume() { resumes.increment(); }
    public void recordCancellation() { cancellations.increment(); }
    public void recordRenewal() { scheduledRenewals.increment(); }
    public void recordScheduledFailure() { scheduledFailures.increment(); }
    public void setActiveSubscriptionsCount(long count) { activeSubscriptionsGauge.set(Math.max(0L, count)); }
}
