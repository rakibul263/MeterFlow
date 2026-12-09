package com.meterflow.metering.application;

import com.meterflow.metering.api.BatchIngestionStatus;
import com.meterflow.metering.api.LateArrivalStatus;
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
 * Bounded-cardinality Micrometer metrics tracking batch ingestion throughput,
 * duplicates, payload conflicts, late-arrival classification, persistence latency, and outbox backlog.
 */
@Component
public class IngestionMetrics {

    private final MeterRegistry registry;
    private final Map<BatchIngestionStatus, Counter> requestCounters = new EnumMap<>(BatchIngestionStatus.class);
    private final Map<LateArrivalStatus, Counter> acceptedByLateStatus = new EnumMap<>(LateArrivalStatus.class);
    private final Counter eventsReceived;
    private final Counter eventsDuplicates;
    private final Counter eventsRejected;
    private final Counter eventsConflicts;
    private final Timer batchDurationTimer;
    private final Timer persistenceDurationTimer;
    private final AtomicLong pendingOutboxGauge = new AtomicLong(0L);

    public IngestionMetrics(MeterRegistry registry) {
        this.registry = registry;
        for (BatchIngestionStatus s : BatchIngestionStatus.values()) {
            requestCounters.put(s, Counter.builder("meterflow.ingestion.requests")
                    .tag("status", s.name())
                    .description("Count of batch ingestion requests by outcome status")
                    .register(registry));
        }
        for (LateArrivalStatus ls : LateArrivalStatus.values()) {
            acceptedByLateStatus.put(ls, Counter.builder("meterflow.ingestion.events.accepted")
                    .tag("late_status", ls.name())
                    .description("Count of accepted usage events by late-arrival status")
                    .register(registry));
        }
        this.eventsReceived = Counter.builder("meterflow.ingestion.events.received")
                .description("Total usage events submitted across batch requests")
                .register(registry);
        this.eventsDuplicates = Counter.builder("meterflow.ingestion.events.duplicates")
                .description("Total idempotent duplicate usage events suppressed")
                .register(registry);
        this.eventsRejected = Counter.builder("meterflow.ingestion.events.rejected")
                .description("Total usage events rejected by validation or metric rules")
                .register(registry);
        this.eventsConflicts = Counter.builder("meterflow.ingestion.events.conflicts")
                .description("Total idempotency key payload conflicts detected")
                .register(registry);
        this.batchDurationTimer = Timer.builder("meterflow.ingestion.batch.duration")
                .description("End-to-end batch ingestion processing duration")
                .register(registry);
        this.persistenceDurationTimer = Timer.builder("meterflow.ingestion.persistence.duration")
                .description("PostgreSQL bulk ingestion persistence duration")
                .register(registry);
        Gauge.builder("meterflow.ingestion.outbox.pending", pendingOutboxGauge, AtomicLong::get)
                .description("Approximate pending usage outbox entries awaiting asynchronous dispatch")
                .register(registry);
    }

    public Timer.Sample startSample() {
        return Timer.start(registry);
    }

    public void recordPersistenceDuration(long durationNanos) {
        persistenceDurationTimer.record(durationNanos, TimeUnit.NANOSECONDS);
    }

    public void recordBatchOutcome(
            Timer.Sample batchSample,
            BatchIngestionStatus status,
            int received,
            int duplicates,
            int conflicts,
            int rejected,
            Map<LateArrivalStatus, Integer> acceptedCounts
    ) {
        batchSample.stop(batchDurationTimer);
        requestCounters.get(status).increment();
        eventsReceived.increment(received);
        eventsDuplicates.increment(duplicates);
        eventsConflicts.increment(conflicts);
        eventsRejected.increment(rejected);
        for (Map.Entry<LateArrivalStatus, Integer> entry : acceptedCounts.entrySet()) {
            int count = entry.getValue();
            if (count > 0) {
                acceptedByLateStatus.get(entry.getKey()).increment(count);
            }
        }
    }

    public void addPendingOutboxDelta(long delta) {
        pendingOutboxGauge.updateAndGet(cur -> Math.max(0L, cur + delta));
    }

    public void setPendingOutboxCount(long count) {
        pendingOutboxGauge.set(Math.max(0L, count));
    }
}

