package com.meterflow.metering.domain;

import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.ContributionStatus;
import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.ProcessingStatus;
import com.meterflow.metering.api.PropertyDataType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Deterministic single-metric window accumulator shared across streaming recomputation,
 * reconciliation checks, and unit verification to ensure zero algorithm drift.
 */
public final class AggregationAccumulator {

    private final MetricDefinition metric;
    private final List<MetricFilter> filters;
    private final Map<String, DistinctValueCanonicalizer.CanonicalDistinctKey> distinctKeys = new HashMap<>();

    private BigDecimal aggregatedValue;
    private String latestValueText;
    private PropertyDataType latestValueType;
    private long eventCount = 0L;
    private Instant firstEventTimestamp;
    private Instant lastEventTimestamp;
    private Instant latestEventTimestamp;
    private UUID latestEventId;

    public AggregationAccumulator(MetricDefinition metric, List<MetricFilter> filters) {
        this.metric = metric;
        this.filters = filters;
        AggregationType type = metric.getAggregationType();
        if (type == AggregationType.SUM || type == AggregationType.COUNT || type == AggregationType.UNIQUE_COUNT) {
            this.aggregatedValue = BigDecimal.ZERO;
        }
    }

    public EvaluationOutcome accumulate(AggregatableUsageRecord event) {
        if (event.processingStatus() == ProcessingStatus.EXPIRED_BEYOND_GRACE
                || event.lateArrivalStatus() == LateArrivalStatus.BEYOND_GRACE_WINDOW) {
            return new EvaluationOutcome(ContributionStatus.BEYOND_GRACE_IGNORED, null);
        }
        if (!MetricFilterEvaluator.matches(filters, event.properties())) {
            return new EvaluationOutcome(ContributionStatus.FILTERED_OUT, null);
        }

        boolean isLate = event.lateArrivalStatus() == LateArrivalStatus.LATE_WITHIN_GRACE;
        ContributionStatus appliedStatus = isLate ? ContributionStatus.LATE_APPLIED : ContributionStatus.APPLIED;

        switch (metric.getAggregationType()) {
            case SUM -> {
                Optional<BigDecimal> opt = EventValueExtractor.extractNumeric(metric, event);
                if (opt.isEmpty()) {
                    return new EvaluationOutcome(ContributionStatus.SKIPPED_NO_VALUE, null);
                }
                BigDecimal val = opt.get();
                this.aggregatedValue = this.aggregatedValue.add(val);
                recordMatchedTimestamp(event.eventTimestamp());
                return new EvaluationOutcome(appliedStatus, val);
            }
            case COUNT -> {
                if (!EventValueExtractor.hasRequiredCountProperty(metric, event)) {
                    return new EvaluationOutcome(ContributionStatus.SKIPPED_NO_VALUE, null);
                }
                recordMatchedTimestamp(event.eventTimestamp());
                this.aggregatedValue = BigDecimal.valueOf(this.eventCount);
                return new EvaluationOutcome(appliedStatus, BigDecimal.ONE);
            }
            case MAXIMUM -> {
                Optional<BigDecimal> opt = EventValueExtractor.extractNumeric(metric, event);
                if (opt.isEmpty()) {
                    return new EvaluationOutcome(ContributionStatus.SKIPPED_NO_VALUE, null);
                }
                BigDecimal val = opt.get();
                this.aggregatedValue = this.aggregatedValue == null ? val : this.aggregatedValue.max(val);
                recordMatchedTimestamp(event.eventTimestamp());
                return new EvaluationOutcome(appliedStatus, val);
            }
            case UNIQUE_COUNT -> {
                Object propRaw = (event.properties() != null && metric.getEventProperty() != null)
                        ? event.properties().get(metric.getEventProperty())
                        : null;
                Optional<DistinctValueCanonicalizer.CanonicalDistinctKey> keyOpt =
                        DistinctValueCanonicalizer.canonicalize(propRaw);
                if (keyOpt.isEmpty()) {
                    return new EvaluationOutcome(ContributionStatus.SKIPPED_NO_VALUE, null);
                }
                var key = keyOpt.get();
                boolean inserted = distinctKeys.putIfAbsent(key.hashHex(), key) == null;
                recordMatchedTimestamp(event.eventTimestamp());
                this.aggregatedValue = BigDecimal.valueOf(distinctKeys.size());
                return new EvaluationOutcome(appliedStatus, inserted ? BigDecimal.ONE : BigDecimal.ZERO);
            }
            case LATEST_VALUE -> {
                Optional<EventValueExtractor.ExtractedLatestValue> extractedOpt =
                        EventValueExtractor.extractLatest(metric, event);
                if (extractedOpt.isEmpty()) {
                    return new EvaluationOutcome(ContributionStatus.SKIPPED_NO_VALUE, null);
                }
                var extracted = extractedOpt.get();
                recordMatchedTimestamp(event.eventTimestamp());
                if (isLaterThanCurrentLatest(event.eventTimestamp(), event.eventId(), this.latestEventTimestamp, this.latestEventId)) {
                    this.latestEventTimestamp = event.eventTimestamp();
                    this.latestEventId = event.eventId();
                    this.aggregatedValue = extracted.numericValue();
                    this.latestValueText = extracted.textValue();
                    this.latestValueType = extracted.valueType();
                }
                return new EvaluationOutcome(appliedStatus, extracted.numericValue());
            }
        }
        return new EvaluationOutcome(ContributionStatus.SKIPPED_NO_VALUE, null);
    }

    /**
     * Deterministic ordering: primary by event_timestamp, tie-breaker by lexicographical UUID string order
     * (matching PostgreSQL unsigned UUID comparison).
     */
    public static boolean isLaterThanCurrentLatest(
            Instant candidateTs,
            UUID candidateId,
            Instant currentTs,
            UUID currentId
    ) {
        if (currentTs == null || currentId == null) {
            return true;
        }
        int tsCmp = candidateTs.compareTo(currentTs);
        if (tsCmp != 0) {
            return tsCmp > 0;
        }
        return candidateId.toString().compareTo(currentId.toString()) > 0;
    }

    private void recordMatchedTimestamp(Instant ts) {
        this.eventCount++;
        if (this.firstEventTimestamp == null || ts.isBefore(this.firstEventTimestamp)) {
            this.firstEventTimestamp = ts;
        }
        if (this.lastEventTimestamp == null || ts.isAfter(this.lastEventTimestamp)) {
            this.lastEventTimestamp = ts;
        }
    }

    public BigDecimal getAggregatedValue() {
        return aggregatedValue;
    }

    public String getLatestValueText() {
        return latestValueText;
    }

    public PropertyDataType getLatestValueType() {
        return latestValueType;
    }

    public long getEventCount() {
        return eventCount;
    }

    public Instant getFirstEventTimestamp() {
        return firstEventTimestamp;
    }

    public Instant getLastEventTimestamp() {
        return lastEventTimestamp;
    }

    public Instant getLatestEventTimestamp() {
        return latestEventTimestamp;
    }

    public UUID getLatestEventId() {
        return latestEventId;
    }

    public Map<String, DistinctValueCanonicalizer.CanonicalDistinctKey> getDistinctKeys() {
        return Map.copyOf(distinctKeys);
    }

    public record EvaluationOutcome(ContributionStatus status, BigDecimal contributedValue) {
    }
}
