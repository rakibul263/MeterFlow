package com.meterflow.metering.application;

import com.meterflow.metering.api.AggregationRevisionReason;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.AggregationWindow;
import com.meterflow.metering.api.ContributionStatus;
import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.MetricFilterDto;
import com.meterflow.metering.api.ProcessingStatus;
import com.meterflow.metering.api.PropertyDataType;
import com.meterflow.metering.api.UsageAggregatedEvent;
import com.meterflow.metering.api.UsageEventAccepted;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.metering.domain.AggregatableUsageRecord;
import com.meterflow.metering.domain.AggregationAccumulator;
import com.meterflow.metering.domain.DistinctValueCanonicalizer;
import com.meterflow.metering.domain.EventValueExtractor;
import com.meterflow.metering.domain.MetricDefinition;
import com.meterflow.metering.domain.MetricFilter;
import com.meterflow.metering.domain.MetricFilterEvaluator;
import com.meterflow.metering.infrastructure.JdbcAggregationStore;
import com.meterflow.metering.infrastructure.MetricDefinitionJpaRepository;
import com.meterflow.metering.infrastructure.MetricFilterJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Incremental idempotent aggregation engine consuming {@link UsageEventAccepted} publications
 * and supporting deterministic event-time late corrections.
 */
@Service
public class IncrementalAggregationService {

    private static final Logger log = LoggerFactory.getLogger(IncrementalAggregationService.class);

    private final MeterFlowAggregationProperties properties;
    private final MetricDefinitionJpaRepository metricRepository;
    private final MetricFilterJpaRepository filterRepository;
    private final JdbcAggregationStore aggregationStore;
    private final AggregationCacheService cacheService;
    private final AggregationMetrics metrics;
    private final ClockProvider clockProvider;
    private final ApplicationEventPublisher eventPublisher;

    public IncrementalAggregationService(
            MeterFlowAggregationProperties properties,
            MetricDefinitionJpaRepository metricRepository,
            MetricFilterJpaRepository filterRepository,
            JdbcAggregationStore aggregationStore,
            AggregationCacheService cacheService,
            AggregationMetrics metrics,
            ClockProvider clockProvider,
            ApplicationEventPublisher eventPublisher
    ) {
        this.properties = properties;
        this.metricRepository = metricRepository;
        this.filterRepository = filterRepository;
        this.aggregationStore = aggregationStore;
        this.cacheService = cacheService;
        this.metrics = metrics;
        this.clockProvider = clockProvider;
        this.eventPublisher = eventPublisher;
    }

    @EventListener
    @Transactional
    public void onUsageEventAccepted(UsageEventAccepted event) {
        try {
            processEventId(event.eventId());
        } catch (Exception ex) {
            metrics.recordEventFailed();
            log.error("Incremental aggregation failed for eventId={} orgId={}",
                    event.eventId(), event.organizationId(), ex);
            throw ex;
        }
    }

    @Transactional
    public boolean processEventId(UUID eventId) {
        Optional<AggregatableUsageRecord> recordOpt = aggregationStore.fetchUsageEventById(eventId);
        if (recordOpt.isEmpty()) {
            return false;
        }
        return processRecord(recordOpt.get());
    }

    @Transactional
    public boolean processRecord(AggregatableUsageRecord event) {
        // The outbox and catch-up scheduler are both allowed to deliver the same event. Only the
        // first delivery should aggregate it; once a worker has committed a terminal status, later
        // deliveries are cheap no-ops instead of opening another aggregation transaction.
        if (event.processingStatus() != ProcessingStatus.PENDING) {
            return false;
        }
        if (event.lateArrivalStatus() == LateArrivalStatus.BEYOND_GRACE_WINDOW) {
            return false;
        }

        long startNanos = System.nanoTime();
        Map<UUID, MetricDefinition> applicableMetrics = resolveApplicableMetrics(event);
        Instant now = clockProvider.now();

        for (MetricDefinition metric : applicableMetrics.values()) {
            List<MetricFilter> filters = filterRepository.findByMetricDefinitionIdOrderByCreatedAtAsc(metric.getId());
            List<MetricFilterDto> filterSnapshot = filters.stream()
                    .map(f -> new MetricFilterDto(f.getPropertyName(), f.getPropertyType(), f.getOperator(), f.unwrappedValue()))
                    .toList();

            for (WindowGranularity granularity : properties.enabledGranularities()) {
                if (granularity == WindowGranularity.CUSTOM) {
                    continue;
                }
                AggregationWindow window = AggregationWindow.alignedFor(granularity, event.eventTimestamp());
                applyEventToWindow(event, metric, filters, filterSnapshot, window, now);
            }
            metrics.recordEventProcessed(metric.getAggregationType());
        }

        ProcessingStatus nextEventStatus = event.lateArrivalStatus() == LateArrivalStatus.LATE_WITHIN_GRACE
                ? ProcessingStatus.LATE_ADJUSTMENT
                : ProcessingStatus.PROCESSED;
        aggregationStore.markUsageEventProcessedIfPending(event.eventId(), nextEventStatus);
        metrics.recordDurationNanos(System.nanoTime() - startNanos);
        return true;
    }

    @Transactional
    public void applyEventToWindow(
            AggregatableUsageRecord event,
            MetricDefinition metric,
            List<MetricFilter> filters,
            List<MetricFilterDto> filterSnapshot,
            AggregationWindow window,
            Instant now
    ) {
        var lockResult = aggregationStore.ensureAndLockAggregation(
                event.organizationId(),
                event.customerId(),
                metric.getId(),
                window.granularity(),
                window.windowStart(),
                window.windowEnd(),
                metric.getAggregationType(),
                metric.getVersion(),
                filterSnapshot,
                now
        );
        var locked = lockResult.row();
        if (lockResult.newlyCreated()) {
            metrics.recordResultCreated();
        }

        if (!MetricFilterEvaluator.matches(filters, event.properties())) {
            aggregationStore.tryClaimEventContribution(
                    locked.id(), event.eventId(), event.organizationId(), metric.getId(),
                    event.eventTimestamp(), ContributionStatus.FILTERED_OUT, null, locked.resultRevision(), now);
            return;
        }

        boolean isLate = event.lateArrivalStatus() == LateArrivalStatus.LATE_WITHIN_GRACE;
        ContributionStatus claimStatus = isLate ? ContributionStatus.LATE_APPLIED : ContributionStatus.APPLIED;

        BigDecimal previousValue = locked.aggregatedValue();
        long previousCount = locked.eventCount();
        long nextRevision = previousCount == 0 ? locked.resultRevision() : locked.resultRevision() + 1;

        BigDecimal nextValue = previousValue;
        String nextLatestText = locked.latestValueText();
        PropertyDataType nextLatestType = locked.latestValueType();
        Instant nextLatestTs = locked.latestEventTimestamp();
        UUID nextLatestId = locked.latestEventId();
        BigDecimal contributedValue = null;
        DistinctValueCanonicalizer.CanonicalDistinctKey distinctKeyToInsert = null;

        switch (metric.getAggregationType()) {
            case SUM -> {
                Optional<BigDecimal> opt = EventValueExtractor.extractNumeric(metric, event);
                if (opt.isEmpty()) {
                    recordSkippedNoValue(locked, event, metric.getId(), now);
                    return;
                }
                contributedValue = opt.get();
                nextValue = (previousValue == null ? BigDecimal.ZERO : previousValue).add(contributedValue);
            }
            case COUNT -> {
                if (!EventValueExtractor.hasRequiredCountProperty(metric, event)) {
                    recordSkippedNoValue(locked, event, metric.getId(), now);
                    return;
                }
                contributedValue = BigDecimal.ONE;
                nextValue = BigDecimal.valueOf(previousCount + 1);
            }
            case MAXIMUM -> {
                Optional<BigDecimal> opt = EventValueExtractor.extractNumeric(metric, event);
                if (opt.isEmpty()) {
                    recordSkippedNoValue(locked, event, metric.getId(), now);
                    return;
                }
                contributedValue = opt.get();
                nextValue = previousValue == null ? contributedValue : previousValue.max(contributedValue);
            }
            case UNIQUE_COUNT -> {
                Object propRaw = (event.properties() != null && metric.getEventProperty() != null)
                        ? event.properties().get(metric.getEventProperty())
                        : null;
                Optional<DistinctValueCanonicalizer.CanonicalDistinctKey> keyOpt =
                        DistinctValueCanonicalizer.canonicalize(propRaw);
                if (keyOpt.isEmpty()) {
                    recordSkippedNoValue(locked, event, metric.getId(), now);
                    return;
                }
                distinctKeyToInsert = keyOpt.get();
                contributedValue = BigDecimal.ONE;
            }
            case LATEST_VALUE -> {
                Optional<EventValueExtractor.ExtractedLatestValue> extractedOpt =
                        EventValueExtractor.extractLatest(metric, event);
                if (extractedOpt.isEmpty()) {
                    recordSkippedNoValue(locked, event, metric.getId(), now);
                    return;
                }
                var extracted = extractedOpt.get();
                contributedValue = extracted.numericValue();
                if (AggregationAccumulator.isLaterThanCurrentLatest(
                        event.eventTimestamp(), event.eventId(), nextLatestTs, nextLatestId)) {
                    nextLatestTs = event.eventTimestamp();
                    nextLatestId = event.eventId();
                    nextValue = extracted.numericValue();
                    nextLatestText = extracted.textValue();
                    nextLatestType = extracted.valueType();
                }
            }
        }

        boolean claimed = aggregationStore.tryClaimEventContribution(
                locked.id(),
                event.eventId(),
                event.organizationId(),
                metric.getId(),
                event.eventTimestamp(),
                claimStatus,
                contributedValue,
                nextRevision,
                now
        );
        if (!claimed) {
            return;
        }

        if (metric.getAggregationType() == AggregationType.UNIQUE_COUNT && distinctKeyToInsert != null) {
            boolean newDistinct = aggregationStore.tryInsertDistinctValue(locked.id(), distinctKeyToInsert, now);
            BigDecimal base = previousValue == null ? BigDecimal.ZERO : previousValue;
            nextValue = newDistinct ? base.add(BigDecimal.ONE) : base;
        }

        long nextCount = previousCount + 1;
        Instant firstTs = (locked.firstEventTimestamp() == null || event.eventTimestamp().isBefore(locked.firstEventTimestamp()))
                ? event.eventTimestamp()
                : locked.firstEventTimestamp();
        Instant lastTs = (locked.lastEventTimestamp() == null || event.eventTimestamp().isAfter(locked.lastEventTimestamp()))
                ? event.eventTimestamp()
                : locked.lastEventTimestamp();

        aggregationStore.updateAggregation(
                locked.id(),
                nextValue,
                nextLatestText,
                nextLatestType,
                nextCount,
                firstTs,
                lastTs,
                nextLatestTs,
                nextLatestId,
                nextRevision,
                metric.getVersion(),
                filterSnapshot,
                now
        );

        AggregationRevisionReason revReason;
        if (previousCount == 0) {
            revReason = AggregationRevisionReason.INITIAL_INGESTION;
        } else if (isLate) {
            revReason = AggregationRevisionReason.LATE_EVENT_CORRECTION;
        } else {
            revReason = AggregationRevisionReason.INCREMENTAL_UPDATE;
        }

        aggregationStore.insertRevision(
                locked.id(),
                nextRevision,
                revReason,
                previousCount == 0 ? null : previousValue,
                nextValue,
                previousCount == 0 ? null : previousCount,
                nextCount,
                event.eventId(),
                null,
                now
        );

        metrics.recordResultUpdated();
        cacheService.evictAfterCommit(event.organizationId(), locked.id());

        eventPublisher.publishEvent(new UsageAggregatedEvent(
                locked.id(),
                event.organizationId(),
                event.customerId(),
                metric.getId(),
                metric.getCode(),
                window.granularity(),
                window.windowStart(),
                window.windowEnd(),
                nextValue,
                nextCount,
                nextRevision
        ));
    }

    private void recordSkippedNoValue(
            JdbcAggregationStore.LockedAggregationRow locked,
            AggregatableUsageRecord event,
            UUID metricId,
            Instant now
    ) {
        aggregationStore.tryClaimEventContribution(
                locked.id(), event.eventId(), event.organizationId(), metricId,
                event.eventTimestamp(), ContributionStatus.SKIPPED_NO_VALUE, null, locked.resultRevision(), now);
    }

    private Map<UUID, MetricDefinition> resolveApplicableMetrics(AggregatableUsageRecord event) {
        Map<UUID, MetricDefinition> byId = new LinkedHashMap<>();
        metricRepository.findByIdAndOrganizationId(event.metricId(), event.organizationId())
                .filter(MetricDefinition::isActive)
                .ifPresent(m -> byId.put(m.getId(), m));
        for (MetricDefinition derived : metricRepository.findByOrganizationIdAndSourceMetricCodeAndActiveTrue(
                event.organizationId(), event.metricCodeSnapshot())) {
            byId.putIfAbsent(derived.getId(), derived);
        }
        return byId;
    }
}
