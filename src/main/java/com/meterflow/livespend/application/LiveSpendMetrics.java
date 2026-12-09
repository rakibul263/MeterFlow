package com.meterflow.livespend.application;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

/**
 * Bounded-cardinality Micrometer metrics tracking live spend calculation duration,
 * cache hits/misses/staleness, threshold crossings, alert publication, and refresh failures.
 */
@Component
public class LiveSpendMetrics {

    private final MeterRegistry registry;
    private final Counter estimateCalculations;
    private final Timer estimateDuration;
    private final Counter cacheHit;
    private final Counter cacheMiss;
    private final Counter cacheStale;
    private final Counter thresholdCrossings;
    private final Counter alertsPublished;
    private final Counter alertsFailed;
    private final Counter refreshFailures;

    public LiveSpendMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.estimateCalculations = Counter.builder("meterflow.spend.estimate.calculations")
                .description("Count of live spend estimate calculations executed")
                .register(registry);
        this.estimateDuration = Timer.builder("meterflow.spend.estimate.duration")
                .description("Duration of live spend estimate calculations")
                .register(registry);
        this.cacheHit = Counter.builder("meterflow.spend.cache.hit")
                .description("Count of live spend cache hits")
                .register(registry);
        this.cacheMiss = Counter.builder("meterflow.spend.cache.miss")
                .description("Count of live spend cache misses")
                .register(registry);
        this.cacheStale = Counter.builder("meterflow.spend.cache.stale")
                .description("Count of stale live spend cache entries evicted or bypassed")
                .register(registry);
        this.thresholdCrossings = Counter.builder("meterflow.budget.threshold.crossings")
                .description("Count of newly detected budget threshold crossings")
                .register(registry);
        this.alertsPublished = Counter.builder("meterflow.budget.alerts.published")
                .description("Count of budget threshold alerts durably published")
                .register(registry);
        this.alertsFailed = Counter.builder("meterflow.budget.alerts.failed")
                .description("Count of failed budget threshold alert publications")
                .register(registry);
        this.refreshFailures = Counter.builder("meterflow.spend.refresh.failures")
                .description("Count of background or event-driven live spend refresh failures")
                .register(registry);
    }

    public Timer.Sample startSample() {
        return Timer.start(registry);
    }

    public void stopCalculationTimer(Timer.Sample sample) {
        sample.stop(estimateDuration);
    }

    public void recordCalculation() { estimateCalculations.increment(); }
    public void recordCacheHit() { cacheHit.increment(); }
    public void recordCacheMiss() { cacheMiss.increment(); }
    public void recordCacheStale() { cacheStale.increment(); }
    public void recordThresholdCrossing() { thresholdCrossings.increment(); }
    public void recordAlertPublished() { alertsPublished.increment(); }
    public void recordAlertFailed() { alertsFailed.increment(); }
    public void recordRefreshFailure() { refreshFailures.increment(); }
}
