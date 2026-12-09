package com.meterflow.metering.application;

import com.meterflow.metering.api.AggregationRunStatus;
import com.meterflow.metering.api.AggregationRunType;
import com.meterflow.metering.api.AggregationType;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bounded-cardinality Micrometer metrics tracking incremental aggregation, recomputations,
 * reconciliation discrepancies, and pending event backlog.
 */
@Component
public class AggregationMetrics {

    private final MeterRegistry registry;
    private final Map<AggregationType, Counter> eventsProcessedByType = new EnumMap<>(AggregationType.class);
    private final Counter eventsFailed;
    private final Counter resultsCreated;
    private final Counter resultsUpdated;
    private final Counter resultsRecomputed;
    private final Counter reconciliationMismatches;
    private final Timer processingDuration;
    private final AtomicLong pendingEventsGauge = new AtomicLong(0L);

    public AggregationMetrics(MeterRegistry registry) {
        this.registry = registry;
        for (AggregationType type : AggregationType.values()) {
            eventsProcessedByType.put(type, Counter.builder("meterflow.aggregation.events.processed")
                    .tag("aggregation_type", type.name())
                    .description("Count of events processed per metric aggregation type")
                    .register(registry));
        }
        this.eventsFailed = Counter.builder("meterflow.aggregation.events.failed")
                .description("Count of usage events failing incremental aggregation")
                .register(registry);
        this.resultsCreated = Counter.builder("meterflow.aggregation.results.created")
                .description("Count of aggregation window rows initially created")
                .register(registry);
        this.resultsUpdated = Counter.builder("meterflow.aggregation.results.updated")
                .description("Count of aggregation window rows updated incrementally")
                .register(registry);
        this.resultsRecomputed = Counter.builder("meterflow.aggregation.results.recomputed")
                .description("Count of aggregation windows rebuilt by recomputation or reconciliation")
                .register(registry);
        this.reconciliationMismatches = Counter.builder("meterflow.aggregation.reconciliation.mismatches")
                .description("Count of reconciliation discrepancies detected")
                .register(registry);
        this.processingDuration = Timer.builder("meterflow.aggregation.processing.duration")
                .description("Duration of aggregation processing and recomputation executions")
                .register(registry);
        Gauge.builder("meterflow.aggregation.pending.events", pendingEventsGauge, AtomicLong::get)
                .description("Approximate count of raw usage events still in PENDING processing status")
                .register(registry);
    }

    public Timer.Sample startSample() {
        return Timer.start(registry);
    }

    public void stopProcessingTimer(Timer.Sample sample) {
        sample.stop(processingDuration);
    }

    public void recordDurationNanos(long nanos) {
        processingDuration.record(nanos, TimeUnit.NANOSECONDS);
    }

    public void recordEventProcessed(AggregationType type) {
        eventsProcessedByType.get(type).increment();
    }

    public void recordEventFailed() {
        eventsFailed.increment();
    }

    public void recordResultCreated() {
        resultsCreated.increment();
    }

    public void recordResultUpdated() {
        resultsUpdated.increment();
    }

    public void recordResultRecomputed() {
        resultsRecomputed.increment();
    }

    public void recordRun(AggregationRunType runType, AggregationRunStatus status) {
        Counter.builder("meterflow.aggregation.runs")
                .tag("run_type", runType.name())
                .tag("status", status.name())
                .description("Aggregation run count by type and outcome")
                .register(registry)
                .increment();
    }

    public void recordMismatches(long count) {
        if (count > 0) {
            reconciliationMismatches.increment(count);
        }
    }

    public void setPendingEventsCount(long count) {
        pendingEventsGauge.set(Math.max(0L, count));
    }
}
