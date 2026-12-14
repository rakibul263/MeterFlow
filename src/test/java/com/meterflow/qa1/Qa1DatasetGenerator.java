package com.meterflow.qa1;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Phase 13 QA1 deterministic dataset generator.
 *
 * Streams the workload batch by batch so a 1,000,000-event run never holds the
 * whole dataset in memory. Determinism: every value is derived from the RNG
 * seeded with (seed + eventIndex), and the event index fully determines
 * customer, metric, quantity and timestamp.
 *
 * Dataset shape (defaults, overridable):
 *  - events:       configurable (target 1,000,000; default 250,000 for CI)
 *  - duplicates:   3% of original events resubmitted with identical payload
 *  - late events: 2% of original events, ingested after period close,
 *                  event timestamps inside the closed period (within 72h policy)
 *  - customers:    40 (30 BDT plan, 10 USD plan)
 *  - metrics:      2 (SUM)
 */
public final class Qa1DatasetGenerator {

    public record GeneratedEvent(
            int eventIndex,
            UUID customerId,
            String metricCode,
            BigDecimal quantity,
            Instant timestamp,
            String idempotencyKey
    ) {
    }

    public record Batch(List<GeneratedEvent> events) {
    }

    private final long seed;
    private final int totalEvents;
    private final int batchSize;
    private final UUID runId;
    private final Instant periodStart;
    private final Instant periodEnd;

    public Qa1DatasetGenerator(long seed, int totalEvents, int batchSize, UUID runId,
                               Instant periodStart, Instant periodEnd) {
        this.seed = seed;
        this.totalEvents = totalEvents;
        this.batchSize = batchSize;
        this.runId = runId;
        this.periodStart = periodStart;
        this.periodEnd = periodEnd;
    }

    public int totalBatches() {
        return (totalEvents + batchSize - 1) / batchSize;
    }

    public int duplicateCount() {
        return totalEvents * 3 / 100;
    }

    public int lateCount() {
        return totalEvents * 2 / 100;
    }

    /** Deterministically generates the event at the given global index. */
    public GeneratedEvent eventAt(int index) {
        Random rng = new Random(seed + index);
        int customerIndex = index % Qa1PricingSpec.TOTAL_CUSTOMERS;
        UUID customerId = Qa1ReferenceCalculator.customerId(customerIndex, runId);
        boolean isApi;
        if (customerIndex < Qa1PricingSpec.BDT_CUSTOMERS) {
            isApi = rng.nextInt(4) != 0;          // 75% API, 25% storage
        } else {
            isApi = true;                          // USD plan uses API only
        }
        String metric = isApi ? Qa1PricingSpec.METRIC_API : Qa1PricingSpec.METRIC_STORAGE;
        BigDecimal quantity;
        if (isApi) {
            quantity = BigDecimal.valueOf(1 + rng.nextInt(10));
        } else {
            quantity = BigDecimal.valueOf(50 + rng.nextInt(4501), 1); // 5.0 .. 455.0
        }
        long spreadMillis = rng.nextLong(ChronoUnit.MILLIS.between(periodStart, periodEnd) - 1);
        Instant ts = periodStart.plusMillis(Math.max(0, spreadMillis));
        return new GeneratedEvent(index, customerId, metric, quantity, ts, "qa1-" + runId + "-" + index);
    }

    /** Returns the on-time bulk batch (original events). */
    public Batch batch(int batchIndex) {
        List<GeneratedEvent> events = new ArrayList<>(batchSize);
        int from = batchIndex * batchSize;
        for (int i = from; i < Math.min(from + batchSize, totalEvents); i++) {
            events.add(eventAt(i));
        }
        return new Batch(events);
    }

    /**
     * Duplicate replay batches: resubmits events [0, duplicateCount) with the
     * identical payload and idempotency key, in batches of batchSize.
     */
    public int duplicateBatchCount() {
        return (duplicateCount() + batchSize - 1) / batchSize;
    }

    public Batch duplicateBatch(int batchIndex) {
        int from = batchIndex * batchSize;
        int to = Math.min(from + batchSize, duplicateCount());
        List<GeneratedEvent> events = new ArrayList<>(Math.max(0, to - from));
        for (int i = from; i < to; i++) {
            events.add(eventAt(i));
        }
        return new Batch(events);
    }

    /**
     * Late event batches: events [0, lateCount) resubmitted with the identical
     * payload, but ingested after the period closes. Their timestamps are inside
     * the closed period (the same events re-derived deterministically, so the
     * expected accepted-unique set is simply the originals; late replay uses a
     * DISTINCT index range so it does not collide with the on-time originals).
     */
    public int lateBatchCount() {
        return (lateCount() + batchSize - 1) / batchSize;
    }

    public Batch lateBatch(int batchIndex) {
        int from = batchIndex * batchSize;
        int to = Math.min(from + batchSize, lateCount());
        List<GeneratedEvent> events = new ArrayList<>(Math.max(0, to - from));
        for (int i = from; i < to; i++) {
            GeneratedEvent base = eventAt(i);
            events.add(new GeneratedEvent(
                    base.eventIndex(), base.customerId(), base.metricCode(), base.quantity(),
                    base.timestamp(), base.idempotencyKey() + "-late"));
        }
        return new Batch(events);
    }

    /**
     * Computes the expected accepted unique usage sums per customer (the same
     * arithmetic the independent reference uses, derived from the generator's
     * own dataset: originals + late replays are DISTINCT events by key).
     */
    public Map<UUID, Qa1ReferenceCalculator.UsageSums> expectedUsageSums() {
        Map<UUID, BigDecimal[]> acc = new HashMap<>();
        for (int i = 0; i < totalEvents; i++) {
            add(acc, eventAt(i));
        }
        for (int b = 0; b < lateBatchCount(); b++) {
            for (GeneratedEvent event : lateBatch(b).events()) {
                add(acc, event);
            }
        }
        Map<UUID, Qa1ReferenceCalculator.UsageSums> sums = new HashMap<>();
        acc.forEach((customerId, arr) -> sums.put(customerId,
                new Qa1ReferenceCalculator.UsageSums(arr[0], arr[1])));
        return sums;
    }

    private void add(Map<UUID, BigDecimal[]> acc, GeneratedEvent event) {
        BigDecimal[] pair = acc.computeIfAbsent(event.customerId(), k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
        if (Qa1PricingSpec.METRIC_API.equals(event.metricCode())) {
            pair[0] = pair[0].add(event.quantity());
        } else {
            pair[1] = pair[1].add(event.quantity());
        }
    }
}
