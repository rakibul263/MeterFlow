package com.meterflow.metering.application;

import com.meterflow.metering.api.AggregationRevisionReason;
import com.meterflow.metering.api.AggregationWindow;
import com.meterflow.metering.api.ContributionStatus;
import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.MetricFilterDto;
import com.meterflow.metering.api.ProcessingStatus;
import com.meterflow.metering.api.PropertyDataType;
import com.meterflow.metering.api.ReconciliationMismatchDto;
import com.meterflow.metering.api.UsageAggregatedEvent;
import com.meterflow.metering.api.UsageAggregationResponse;
import com.meterflow.metering.domain.AggregatableUsageRecord;
import com.meterflow.metering.domain.AggregationAccumulator;
import com.meterflow.metering.domain.MetricDefinition;
import com.meterflow.metering.domain.MetricFilter;
import com.meterflow.metering.domain.UsageAggregation;
import com.meterflow.metering.infrastructure.JdbcAggregationStore;
import com.meterflow.metering.infrastructure.MetricFilterJpaRepository;
import com.meterflow.metering.infrastructure.UsageAggregationJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import jakarta.persistence.EntityManager;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Isolated Spring bean executing locked, streaming-chunked recomputations and read-only
 * reconciliation passes inside a single atomic PostgreSQL transaction.
 */
@Service
public class AggregationTransactionalExecutor {

    private final MeterFlowAggregationProperties properties;
    private final MetricFilterJpaRepository filterRepository;
    private final UsageAggregationJpaRepository aggregationRepository;
    private final JdbcAggregationStore aggregationStore;
    private final AggregationCacheService cacheService;
    private final AggregationMetrics metrics;
    private final ClockProvider clockProvider;
    private final ApplicationEventPublisher eventPublisher;
    private final EntityManager entityManager;

    public AggregationTransactionalExecutor(
            MeterFlowAggregationProperties properties,
            MetricFilterJpaRepository filterRepository,
            UsageAggregationJpaRepository aggregationRepository,
            JdbcAggregationStore aggregationStore,
            AggregationCacheService cacheService,
            AggregationMetrics metrics,
            ClockProvider clockProvider,
            ApplicationEventPublisher eventPublisher,
            EntityManager entityManager
    ) {
        this.properties = properties;
        this.filterRepository = filterRepository;
        this.aggregationRepository = aggregationRepository;
        this.aggregationStore = aggregationStore;
        this.cacheService = cacheService;
        this.metrics = metrics;
        this.clockProvider = clockProvider;
        this.eventPublisher = eventPublisher;
        this.entityManager = entityManager;
    }

    @Transactional
    public ExecutionOutcome execute(
            UUID runId,
            UUID organizationId,
            UUID customerId,
            MetricDefinition metric,
            AggregationWindow window,
            boolean reconcileOnly,
            boolean applyCorrectionsOnMismatch
    ) {
        String lockKey = "recompute:" + organizationId + ":" + customerId + ":" + metric.getId()
                + ":" + window.granularity().name() + ":" + window.windowStart() + ":" + window.windowEnd();
        aggregationStore.acquireAdvisoryTransactionLock(lockKey);

        List<MetricFilter> filters = filterRepository.findByMetricDefinitionIdOrderByCreatedAtAsc(metric.getId());
        List<MetricFilterDto> filterDtos = filters.stream()
                .map(f -> new MetricFilterDto(f.getPropertyName(), f.getPropertyType(), f.getOperator(), f.unwrappedValue()))
                .toList();

        Optional<UsageAggregation> existingOpt = aggregationRepository
                .findByOrganizationIdAndCustomerIdAndMetricDefinitionIdAndGranularityAndWindowStartAndWindowEndAndAggregationType(
                        organizationId,
                        customerId,
                        metric.getId(),
                        window.granularity(),
                        window.windowStart(),
                        window.windowEnd(),
                        metric.getAggregationType()
                );

        if (reconcileOnly) {
            return runReconciliationPass(
                    runId, organizationId, customerId, metric, filters, filterDtos,
                    window, existingOpt, applyCorrectionsOnMismatch
            );
        }

        UsageAggregationResponse rebuilt = performAtomicRebuild(
                runId, organizationId, customerId, metric, filters, filterDtos,
                window, AggregationRevisionReason.RECOMPUTATION
        );
        List<ReconciliationMismatchDto> mismatches = detectMismatch(
                existingOpt,
                rebuilt.id(),
                organizationId,
                customerId,
                metric.getId(),
                window,
                rebuilt.aggregatedValue(),
                rebuilt.latestValueText(),
                rebuilt.latestValueType(),
                rebuilt.latestEventTimestamp(),
                rebuilt.latestEventId(),
                rebuilt.eventCount(),
                true
        );
        return new ExecutionOutcome(rebuilt.eventCount(), 0L, rebuilt.eventCount(), mismatches, rebuilt);
    }

    private ExecutionOutcome runReconciliationPass(
            UUID runId,
            UUID organizationId,
            UUID customerId,
            MetricDefinition metric,
            List<MetricFilter> filters,
            List<MetricFilterDto> filterDtos,
            AggregationWindow window,
            Optional<UsageAggregation> existingOpt,
            boolean applyCorrectionsOnMismatch
    ) {
        AggregationAccumulator accumulator = new AggregationAccumulator(metric, filters);
        long totalScanned = 0L;
        long totalSkipped = 0L;

        Instant cursorTs = null;
        UUID cursorId = null;
        int chunkSize = properties.recomputeChunkSize();

        while (true) {
            List<AggregatableUsageRecord> page = aggregationStore.fetchWindowEventsPage(
                    organizationId, customerId, metric.getId(), metric.getSourceMetricCode(),
                    window.windowStart(), window.windowEnd(), cursorTs, cursorId, chunkSize);
            if (page.isEmpty()) {
                break;
            }
            for (AggregatableUsageRecord rec : page) {
                totalScanned++;
                var outcome = accumulator.accumulate(rec);
                if (outcome.status() != ContributionStatus.APPLIED
                        && outcome.status() != ContributionStatus.LATE_APPLIED) {
                    totalSkipped++;
                }
                cursorTs = rec.eventTimestamp();
                cursorId = rec.eventId();
            }
            if (page.size() < chunkSize) {
                break;
            }
        }

        UUID existingAggId = existingOpt.map(UsageAggregation::getId).orElse(null);
        List<ReconciliationMismatchDto> mismatches = detectMismatch(
                existingOpt,
                existingAggId,
                organizationId,
                customerId,
                metric.getId(),
                window,
                accumulator.getAggregatedValue(),
                accumulator.getLatestValueText(),
                accumulator.getLatestValueType(),
                accumulator.getLatestEventTimestamp(),
                accumulator.getLatestEventId(),
                accumulator.getEventCount(),
                applyCorrectionsOnMismatch
        );

        if (!mismatches.isEmpty()) {
            metrics.recordMismatches(mismatches.size());
        }

        if (mismatches.isEmpty() || !applyCorrectionsOnMismatch) {
            UsageAggregationResponse currentView = existingOpt.map(e -> toResponse(e, metric.getCode())).orElse(null);
            return new ExecutionOutcome(totalScanned, totalSkipped, 0L, mismatches, currentView);
        }

        UsageAggregationResponse corrected = performAtomicRebuild(
                runId, organizationId, customerId, metric, filters, filterDtos,
                window, AggregationRevisionReason.RECONCILIATION_CORRECTION
        );
        List<ReconciliationMismatchDto> updatedMismatches = mismatches.stream()
                .map(m -> new ReconciliationMismatchDto(
                        corrected.id(), m.customerId(), m.metricId(), m.granularity(),
                        m.windowStart(), m.windowEnd(), m.existingValue(), m.recomputedValue(),
                        m.existingEventCount(), m.recomputedEventCount(), true))
                .toList();
        return new ExecutionOutcome(totalScanned, totalSkipped, corrected.eventCount(), updatedMismatches, corrected);
    }

    private UsageAggregationResponse performAtomicRebuild(
            UUID runId,
            UUID organizationId,
            UUID customerId,
            MetricDefinition metric,
            List<MetricFilter> filters,
            List<MetricFilterDto> filterDtos,
            AggregationWindow window,
            AggregationRevisionReason reason
    ) {
        Instant now = clockProvider.now();
        var lockResult = aggregationStore.ensureAndLockAggregation(
                organizationId,
                customerId,
                metric.getId(),
                window.granularity(),
                window.windowStart(),
                window.windowEnd(),
                metric.getAggregationType(),
                metric.getVersion(),
                filterDtos,
                now
        );
        var locked = lockResult.row();

        // A recomputation is often invoked as a consistency check (late-event detection, live-spend
        // fallback) even when no new usage has arrived. Publishing a new revision and
        // UsageAggregatedEvent in that case creates an endless event -> recompute -> event loop.
        // Preview the rebuild first and return the existing revision when the derived state is
        // identical. Internal processing/distinct rows are already consistent in that case.
        if (!lockResult.newlyCreated()) {
            AggregationAccumulator preview = accumulateWindow(
                    organizationId, customerId, metric, filters, window);
            if (rebuildIsNoOp(locked, preview, metric)) {
                UsageAggregation unchanged = entityManager.find(UsageAggregation.class, locked.id());
                if (unchanged != null) {
                    return toResponse(unchanged, metric.getCode());
                }
            }
        }

        long nextRevision = (lockResult.newlyCreated() && locked.eventCount() == 0 && locked.resultRevision() == 1)
                ? 1L
                : locked.resultRevision() + 1L;

        // Clears only inside uncommitted TX; failure rolls back cleanly leaving prior state untouched
        aggregationStore.clearStateForAtomicRecompute(locked.id());

        AggregationAccumulator accumulator = new AggregationAccumulator(metric, filters);
        Instant cursorTs = null;
        UUID cursorId = null;
        int chunkSize = properties.recomputeChunkSize();

        while (true) {
            List<AggregatableUsageRecord> page = aggregationStore.fetchWindowEventsPage(
                    organizationId, customerId, metric.getId(), metric.getSourceMetricCode(),
                    window.windowStart(), window.windowEnd(), cursorTs, cursorId, chunkSize);
            if (page.isEmpty()) {
                break;
            }
            List<JdbcAggregationStore.ProcessingInsertRow> chunkProcessing = new ArrayList<>(page.size());
            for (AggregatableUsageRecord rec : page) {
                var eval = accumulator.accumulate(rec);
                chunkProcessing.add(new JdbcAggregationStore.ProcessingInsertRow(
                        locked.id(),
                        rec.eventId(),
                        organizationId,
                        metric.getId(),
                        rec.eventTimestamp(),
                        eval.status(),
                        eval.contributedValue(),
                        nextRevision
                ));
                if (rec.processingStatus() == ProcessingStatus.PENDING) {
                    ProcessingStatus nextStatus = rec.lateArrivalStatus() == LateArrivalStatus.LATE_WITHIN_GRACE
                            ? ProcessingStatus.LATE_ADJUSTMENT
                            : ProcessingStatus.PROCESSED;
                    aggregationStore.markUsageEventProcessedIfPending(rec.eventId(), nextStatus);
                }
                cursorTs = rec.eventTimestamp();
                cursorId = rec.eventId();
            }
            aggregationStore.insertProcessingBatch(chunkProcessing, now);
            if (page.size() < chunkSize) {
                break;
            }
        }

        if (!accumulator.getDistinctKeys().isEmpty()) {
            aggregationStore.insertDistinctValuesBatch(
                    locked.id(), accumulator.getDistinctKeys().values(), now);
        }

        aggregationStore.updateAggregation(
                locked.id(),
                accumulator.getAggregatedValue(),
                accumulator.getLatestValueText(),
                accumulator.getLatestValueType(),
                accumulator.getEventCount(),
                accumulator.getFirstEventTimestamp(),
                accumulator.getLastEventTimestamp(),
                accumulator.getLatestEventTimestamp(),
                accumulator.getLatestEventId(),
                nextRevision,
                metric.getVersion(),
                filterDtos,
                now
        );

        aggregationStore.insertRevision(
                locked.id(),
                nextRevision,
                reason,
                lockResult.newlyCreated() && locked.eventCount() == 0 ? null : locked.aggregatedValue(),
                accumulator.getAggregatedValue(),
                lockResult.newlyCreated() && locked.eventCount() == 0 ? null : locked.eventCount(),
                accumulator.getEventCount(),
                null,
                runId,
                now
        );

        metrics.recordResultRecomputed();
        cacheService.evictAfterCommit(organizationId, locked.id());

        // The rebuild updates the aggregation through JDBC, bypassing the JPA persistence context.
        // Refresh any already-managed snapshot so callers reading the aggregation later in the
        // same transaction observe the recomputed value instead of the stale pre-rebuild state.
        UsageAggregation managedAggregation = entityManager.find(UsageAggregation.class, locked.id());
        if (managedAggregation != null) {
            entityManager.refresh(managedAggregation);
        }

        UsageAggregationResponse response = new UsageAggregationResponse(
                locked.id(),
                organizationId,
                customerId,
                metric.getId(),
                metric.getCode(),
                metric.getAggregationType(),
                window.granularity(),
                window.windowStart(),
                window.windowEnd(),
                accumulator.getAggregatedValue(),
                accumulator.getLatestValueText(),
                accumulator.getLatestValueType(),
                accumulator.getEventCount(),
                nextRevision,
                metric.getVersion(),
                accumulator.getFirstEventTimestamp(),
                accumulator.getLastEventTimestamp(),
                accumulator.getLatestEventTimestamp(),
                accumulator.getLatestEventId(),
                now
        );

        eventPublisher.publishEvent(new UsageAggregatedEvent(
                locked.id(),
                organizationId,
                customerId,
                metric.getId(),
                metric.getCode(),
                window.granularity(),
                window.windowStart(),
                window.windowEnd(),
                accumulator.getAggregatedValue(),
                accumulator.getEventCount(),
                nextRevision
        ));

        return response;
    }

    private AggregationAccumulator accumulateWindow(
            UUID organizationId,
            UUID customerId,
            MetricDefinition metric,
            List<MetricFilter> filters,
            AggregationWindow window
    ) {
        AggregationAccumulator accumulator = new AggregationAccumulator(metric, filters);
        Instant cursorTs = null;
        UUID cursorId = null;
        int chunkSize = properties.recomputeChunkSize();
        while (true) {
            List<AggregatableUsageRecord> page = aggregationStore.fetchWindowEventsPage(
                    organizationId, customerId, metric.getId(), metric.getSourceMetricCode(),
                    window.windowStart(), window.windowEnd(), cursorTs, cursorId, chunkSize);
            if (page.isEmpty()) {
                break;
            }
            for (AggregatableUsageRecord rec : page) {
                accumulator.accumulate(rec);
                cursorTs = rec.eventTimestamp();
                cursorId = rec.eventId();
            }
            if (page.size() < chunkSize) {
                break;
            }
        }
        return accumulator;
    }

    private boolean rebuildIsNoOp(
            JdbcAggregationStore.LockedAggregationRow locked,
            AggregationAccumulator accumulator,
            MetricDefinition metric
    ) {
        if (locked.sourceVersion() != metric.getVersion()) {
            return false;
        }
        if (locked.eventCount() != accumulator.getEventCount()) {
            return false;
        }
        if (!sameDecimal(locked.aggregatedValue(), accumulator.getAggregatedValue())) {
            return false;
        }
        return Objects.equals(locked.latestValueText(), accumulator.getLatestValueText())
                && Objects.equals(locked.latestValueType(), accumulator.getLatestValueType())
                && Objects.equals(locked.firstEventTimestamp(), accumulator.getFirstEventTimestamp())
                && Objects.equals(locked.lastEventTimestamp(), accumulator.getLastEventTimestamp())
                && Objects.equals(locked.latestEventTimestamp(), accumulator.getLatestEventTimestamp())
                && Objects.equals(locked.latestEventId(), accumulator.getLatestEventId());
    }

    private boolean sameDecimal(BigDecimal left, BigDecimal right) {
        if (left == null || right == null) {
            return left == right;
        }
        return left.compareTo(right) == 0;
    }

    private List<ReconciliationMismatchDto> detectMismatch(
            Optional<UsageAggregation> existingOpt,
            UUID aggregationId,
            UUID organizationId,
            UUID customerId,
            UUID metricId,
            AggregationWindow window,
            BigDecimal recomputedValue,
            String recomputedLatestText,
            PropertyDataType recomputedLatestType,
            Instant recomputedLatestTs,
            UUID recomputedLatestId,
            long recomputedCount,
            boolean corrected
    ) {
        if (existingOpt.isEmpty()) {
            if (recomputedCount == 0) {
                return List.of();
            }
            return List.of(new ReconciliationMismatchDto(
                    aggregationId, customerId, metricId, window.granularity(),
                    window.windowStart(), window.windowEnd(),
                    null, recomputedValue, 0L, recomputedCount, corrected));
        }

        UsageAggregation existing = existingOpt.get();
        boolean countMismatch = existing.getEventCount() != recomputedCount;
        boolean valueMismatch = !decimalsEqual(existing.getAggregatedValue(), recomputedValue);
        boolean latestMismatch = !Objects.equals(existing.getLatestValueText(), recomputedLatestText)
                || existing.getLatestValueType() != recomputedLatestType
                || !Objects.equals(existing.getLatestEventTimestamp(), recomputedLatestTs)
                || !Objects.equals(existing.getLatestEventId(), recomputedLatestId);

        if (countMismatch || valueMismatch || latestMismatch) {
            return List.of(new ReconciliationMismatchDto(
                    existing.getId(),
                    customerId,
                    metricId,
                    window.granularity(),
                    window.windowStart(),
                    window.windowEnd(),
                    existing.getAggregatedValue(),
                    recomputedValue,
                    existing.getEventCount(),
                    recomputedCount,
                    corrected
            ));
        }
        return List.of();
    }

    private static boolean decimalsEqual(BigDecimal a, BigDecimal b) {
        if (a == null && b == null) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        return a.compareTo(b) == 0;
    }

    public static UsageAggregationResponse toResponse(UsageAggregation entity, String metricCode) {
        return new UsageAggregationResponse(
                entity.getId(),
                entity.getOrganizationId(),
                entity.getCustomerId(),
                entity.getMetricDefinitionId(),
                metricCode,
                entity.getAggregationType(),
                entity.getGranularity(),
                entity.getWindowStart(),
                entity.getWindowEnd(),
                entity.getAggregatedValue(),
                entity.getLatestValueText(),
                entity.getLatestValueType(),
                entity.getEventCount(),
                entity.getResultRevision(),
                entity.getSourceVersion(),
                entity.getFirstEventTimestamp(),
                entity.getLastEventTimestamp(),
                entity.getLatestEventTimestamp(),
                entity.getLatestEventId(),
                entity.getCalculatedAt()
        );
    }

    public record ExecutionOutcome(
            long eventsProcessed,
            long eventsSkipped,
            long eventsCorrected,
            List<ReconciliationMismatchDto> mismatches,
            UsageAggregationResponse aggregationResult
    ) {
    }
}
