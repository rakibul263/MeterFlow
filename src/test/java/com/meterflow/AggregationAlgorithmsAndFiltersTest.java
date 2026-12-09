package com.meterflow;

import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.AggregationWindow;
import com.meterflow.metering.api.FilterCombinator;
import com.meterflow.metering.api.FilterOperator;
import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.ProcessingStatus;
import com.meterflow.metering.api.PropertyDataType;
import com.meterflow.metering.domain.AggregatableUsageRecord;
import com.meterflow.metering.domain.AggregationAccumulator;
import com.meterflow.metering.domain.DistinctValueCanonicalizer;
import com.meterflow.metering.domain.MetricDefinition;
import com.meterflow.metering.domain.MetricFilter;
import com.meterflow.metering.domain.MetricFilterEvaluator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests verifying all five aggregation algorithms, type-aware filter evaluation,
 * canonical distinct keys, and half-open UTC time-window boundaries.
 */
class AggregationAlgorithmsAndFiltersTest {

    private final UUID orgId = UUID.randomUUID();
    private final UUID custId = UUID.randomUUID();
    private final Instant t0 = Instant.parse("2026-12-08T10:00:00Z");

    @Test
    void sumCountMaximumUniqueCountAndLatestValueComputeExactDeterministicResults() {
        // SUM with high-precision decimals + zero-event initial state
        var sumMetric = metric(AggregationType.SUM, null, null);
        var sumAcc = new AggregationAccumulator(sumMetric, List.of());
        assertThat(sumAcc.getAggregatedValue()).isEqualByComparingTo("0");
        sumAcc.accumulate(event(UUID.randomUUID(), new BigDecimal("10.125000"), t0, Map.of()));
        sumAcc.accumulate(event(UUID.randomUUID(), new BigDecimal("20.000500"), t0.plusSeconds(10), Map.of()));
        sumAcc.accumulate(event(UUID.randomUUID(), new BigDecimal("15"), t0.plusSeconds(20), Map.of()));
        assertThat(sumAcc.getAggregatedValue()).isEqualByComparingTo("45.1255");
        assertThat(sumAcc.getEventCount()).isEqualTo(3L);

        // COUNT ignores quantities cleanly
        var countMetric = metric(AggregationType.COUNT, null, null);
        var countAcc = new AggregationAccumulator(countMetric, List.of());
        countAcc.accumulate(event(UUID.randomUUID(), new BigDecimal("100"), t0, Map.of()));
        countAcc.accumulate(event(UUID.randomUUID(), new BigDecimal("500"), t0.plusSeconds(1), Map.of()));
        countAcc.accumulate(event(UUID.randomUUID(), new BigDecimal("25"), t0.plusSeconds(2), Map.of()));
        assertThat(countAcc.getAggregatedValue()).isEqualByComparingTo("3");
        assertThat(countAcc.getEventCount()).isEqualTo(3L);

        // MAXIMUM supports negative property values, decimals, ties, and null empty window
        var maxMetric = metric(AggregationType.MAXIMUM, "delta_temp", PropertyDataType.NUMBER);
        var emptyMax = new AggregationAccumulator(maxMetric, List.of());
        assertThat(emptyMax.getAggregatedValue()).isNull();
        emptyMax.accumulate(event(UUID.randomUUID(), BigDecimal.ONE, t0, Map.of("delta_temp", new BigDecimal("-10.5"))));
        emptyMax.accumulate(event(UUID.randomUUID(), BigDecimal.ONE, t0.plusSeconds(1), Map.of("delta_temp", new BigDecimal("-2.25"))));
        emptyMax.accumulate(event(UUID.randomUUID(), BigDecimal.ONE, t0.plusSeconds(2), Map.of("delta_temp", new BigDecimal("-2.25"))));
        assertThat(emptyMax.getAggregatedValue()).isEqualByComparingTo("-2.25");
        assertThat(emptyMax.getEventCount()).isEqualTo(3L);

        // UNIQUE_COUNT distinguishes string "123" from number 123, unifies 10 vs 10.0, skips missing/null
        var uniqueMetric = metric(AggregationType.UNIQUE_COUNT, "actor_id", PropertyDataType.STRING);
        var uniqueAcc = new AggregationAccumulator(uniqueMetric, List.of());
        uniqueAcc.accumulate(event(UUID.randomUUID(), BigDecimal.ONE, t0, Map.of("actor_id", "123")));
        uniqueAcc.accumulate(event(UUID.randomUUID(), BigDecimal.ONE, t0.plusSeconds(1), Map.of("actor_id", 123)));
        uniqueAcc.accumulate(event(UUID.randomUUID(), BigDecimal.ONE, t0.plusSeconds(2), Map.of("actor_id", 10)));
        uniqueAcc.accumulate(event(UUID.randomUUID(), BigDecimal.ONE, t0.plusSeconds(3), Map.of("actor_id", new BigDecimal("10.00"))));
        uniqueAcc.accumulate(event(UUID.randomUUID(), BigDecimal.ONE, t0.plusSeconds(4), Map.of()));
        assertThat(uniqueAcc.getAggregatedValue()).isEqualByComparingTo("3");
        assertThat(uniqueAcc.getEventCount()).isEqualTo(4L);
        assertThat(DistinctValueCanonicalizer.canonicalize("123").orElseThrow().hashHex())
                .isNotEqualTo(DistinctValueCanonicalizer.canonicalize(123).orElseThrow().hashHex());

        // LATEST_VALUE orders by eventTimestamp + deterministic UUID tie-breaking regardless of arrival order
        var latestMetric = metric(AggregationType.LATEST_VALUE, null, PropertyDataType.NUMBER);
        var latestAcc = new AggregationAccumulator(latestMetric, List.of());
        UUID lowId = UUID.fromString("019446a0-0000-7000-8000-000000000001");
        UUID highId = UUID.fromString("019446a0-0000-7000-8000-000000000002");

        // Newer arrives first, older late arrival does NOT overwrite, tie at exact same timestamp chooses higher UUID
        latestAcc.accumulate(event(lowId, new BigDecimal("150"), t0.plusSeconds(60), Map.of()));
        latestAcc.accumulate(event(UUID.randomUUID(), new BigDecimal("100"), t0, Map.of()));
        latestAcc.accumulate(event(highId, new BigDecimal("175"), t0.plusSeconds(60), Map.of()));
        assertThat(latestAcc.getAggregatedValue()).isEqualByComparingTo("175");
        assertThat(latestAcc.getLatestEventId()).isEqualTo(highId);
        assertThat(latestAcc.getEventCount()).isEqualTo(3L);
    }

    @Test
    void filterEvaluatorEnforcesTypeAwarenessAndNullSafetyUnderAndOrComposition() {
        MetricFilter regionIn = filter("region", PropertyDataType.STRING, FilterOperator.IN, List.of("asia", "europe"));
        MetricFilter tierGte = filter("tokens", PropertyDataType.NUMBER, FilterOperator.GREATER_THAN_OR_EQUAL, 100);
        MetricFilter notTest = filter("env", PropertyDataType.STRING, FilterOperator.NOT_EQUALS, "test");

        Map<String, Object> matching = Map.of("region", "asia", "tokens", 250, "env", "prod");
        Map<String, Object> missingProp = Map.of("region", "asia", "tokens", 250);
        Map<String, Object> wrongType = Map.of("region", "asia", "tokens", "250", "env", "prod");

        assertThat(MetricFilterEvaluator.matches(List.of(regionIn, tierGte, notTest), matching)).isTrue();
        assertThat(MetricFilterEvaluator.matches(List.of(regionIn, tierGte, notTest), missingProp)).isFalse();
        assertThat(MetricFilterEvaluator.matches(List.of(regionIn, tierGte, notTest), wrongType)).isFalse();
        assertThat(MetricFilterEvaluator.matches(
                List.of(regionIn, tierGte, notTest), Map.of("env", "prod"), FilterCombinator.OR)).isTrue();
    }

    @Test
    void timeWindowsEnforceHalfOpenUtcBoundariesAcrossDstAndMonthBoundaries() {
        // 2026-11-30T23:59:59.999999Z vs 2026-12-01T00:00:00Z + offset conversion
        Instant decMidnightUtc = Instant.parse("2026-12-01T00:00:00Z");
        Instant novBoundary = decMidnightUtc.minusNanos(1000);
        Instant offsetInstantAtBoundary = OffsetDateTime.parse("2026-12-01T06:00:00+06:00").toInstant();

        AggregationWindow novMonthly = AggregationWindow.monthly(novBoundary);
        AggregationWindow decMonthly = AggregationWindow.monthly(decMidnightUtc);

        assertThat(novMonthly.windowEnd()).isEqualTo(decMonthly.windowStart());
        assertThat(novMonthly.contains(novBoundary)).isTrue();
        assertThat(novMonthly.contains(decMidnightUtc)).isFalse();
        assertThat(decMonthly.contains(offsetInstantAtBoundary)).isTrue();

        AggregationWindow hourWindow = AggregationWindow.hourly(Instant.parse("2026-03-08T01:30:00-05:00"));
        assertThat(hourWindow.windowStart()).isEqualTo(Instant.parse("2026-03-08T06:00:00Z"));
        assertThat(hourWindow.windowEnd()).isEqualTo(Instant.parse("2026-03-08T07:00:00Z"));
    }

    private MetricDefinition metric(AggregationType agg, String prop, PropertyDataType type) {
        return new MetricDefinition(
                UUID.randomUUID(), orgId, "TEST_" + agg.name(), "TEST_" + agg.name(),
                "Test Metric", null, "units", agg, prop, type, Map.of(), t0);
    }

    private MetricFilter filter(String prop, PropertyDataType type, FilterOperator op, Object val) {
        return new MetricFilter(UUID.randomUUID(), UUID.randomUUID(), prop, type, op, val, t0);
    }

    private AggregatableUsageRecord event(UUID id, BigDecimal qty, Instant ts, Map<String, Object> props) {
        return new AggregatableUsageRecord(
                id, orgId, custId, UUID.randomUUID(), "TEST", qty, ts, ts.plusSeconds(1),
                props, LateArrivalStatus.ON_TIME, ProcessingStatus.PENDING);
    }
}
