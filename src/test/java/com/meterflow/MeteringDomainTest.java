package com.meterflow;

import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.BillingPeriodBoundaryProvider;
import com.meterflow.metering.api.FilterOperator;
import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.MetricFilterDto;
import com.meterflow.metering.api.ProcessingStatus;
import com.meterflow.metering.api.PropertyDataType;
import com.meterflow.metering.application.LateArrivalClassifier;
import com.meterflow.metering.application.MeterFlowIngestionProperties;
import com.meterflow.metering.domain.CanonicalEventHasher;
import com.meterflow.metering.domain.MetricCodeNormalizer;
import com.meterflow.metering.domain.MetricConfigurationValidator;
import com.meterflow.metering.domain.MeteringErrorCode;
import com.meterflow.metering.domain.MeteringException;
import com.meterflow.metering.domain.PropertyValidator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests covering Phase 3 metric configuration rules, filter typing, quantity/property bounds,
 * canonical event hashing, and 72-hour late-arrival classification boundaries.
 */
class MeteringDomainTest {

    @Test
    void metricConfigurationValidatesAllFiveAggregationTypesAndFilterCompatibility() {
        MetricConfigurationValidator.validateMetricConfiguration(
                AggregationType.COUNT, null, null,
                List.of(new MetricFilterDto("region", PropertyDataType.STRING, FilterOperator.IN, List.of("asia", "eu")))
        );
        MetricConfigurationValidator.validateMetricConfiguration(
                AggregationType.SUM, null, null,
                List.of(new MetricFilterDto("tokens", PropertyDataType.NUMBER, FilterOperator.GREATER_THAN_OR_EQUAL, 100))
        );
        MetricConfigurationValidator.validateMetricConfiguration(
                AggregationType.MAXIMUM, "storage_gb", PropertyDataType.NUMBER, List.of()
        );
        MetricConfigurationValidator.validateMetricConfiguration(
                AggregationType.UNIQUE_COUNT, "user_id", PropertyDataType.STRING, List.of()
        );
        MetricConfigurationValidator.validateMetricConfiguration(
                AggregationType.LATEST_VALUE, "seats", PropertyDataType.NUMBER,
                List.of(new MetricFilterDto("billable", PropertyDataType.BOOLEAN, FilterOperator.EQUALS, true))
        );

        // UNIQUE_COUNT without eventProperty fails
        assertThatThrownBy(() -> MetricConfigurationValidator.validateMetricConfiguration(
                AggregationType.UNIQUE_COUNT, "   ", PropertyDataType.STRING, List.of()))
                .isInstanceOf(MeteringException.class)
                .satisfies(e -> assertThat(((MeteringException) e).getErrorCode())
                        .isEqualTo(MeteringErrorCode.INVALID_METRIC_CONFIGURATION));

        // SUM with STRING property type fails
        assertThatThrownBy(() -> MetricConfigurationValidator.validateMetricConfiguration(
                AggregationType.SUM, "model", PropertyDataType.STRING, List.of()))
                .isInstanceOf(MeteringException.class);

        // STRING with range operator fails
        assertThatThrownBy(() -> MetricConfigurationValidator.validateAndNormalizeFilterValue(
                new MetricFilterDto("region", PropertyDataType.STRING, FilterOperator.GREATER_THAN, "a")))
                .isInstanceOf(MeteringException.class);

        // BOOLEAN with IN operator fails
        assertThatThrownBy(() -> MetricConfigurationValidator.validateAndNormalizeFilterValue(
                new MetricFilterDto("active", PropertyDataType.BOOLEAN, FilterOperator.IN, List.of(true))))
                .isInstanceOf(MeteringException.class);
    }

    @Test
    void propertyValidatorEnforcesNumericPrecisionAndSafeFlatProperties() {
        assertThat(PropertyValidator.validateQuantity(new BigDecimal("123456.123450")))
                .isEqualTo(new BigDecimal("123456.12345"));
        assertThat(PropertyValidator.validateQuantity(new BigDecimal("0.000")))
                .isEqualTo(BigDecimal.ZERO);

        assertThatThrownBy(() -> PropertyValidator.validateQuantity(new BigDecimal("-0.01")))
                .isInstanceOf(MeteringException.class)
                .satisfies(e -> assertThat(((MeteringException) e).getErrorCode()).isEqualTo(MeteringErrorCode.QUANTITY_INVALID));

        // More than 6 decimal places rejected rather than silently rounded
        assertThatThrownBy(() -> PropertyValidator.validateQuantity(new BigDecimal("1.1234567")))
                .isInstanceOf(MeteringException.class)
                .satisfies(e -> assertThat(((MeteringException) e).getErrorCode()).isEqualTo(MeteringErrorCode.QUANTITY_INVALID));

        // Rejects nested objects and non-finite numbers
        assertThatThrownBy(() -> PropertyValidator.validateAndCanonicalizeProperties(
                Map.of("nested", Map.of("k", "v")), 32, 64, 512))
                .isInstanceOf(MeteringException.class);

        assertThatThrownBy(() -> PropertyValidator.validateAndCanonicalizeProperties(
                Map.of("bad_float", Double.NaN), 32, 64, 512))
                .isInstanceOf(MeteringException.class);

        // Rejects property key with SQL injection characters
        assertThatThrownBy(() -> PropertyValidator.validatePropertyName("region; DROP TABLE usage_events", 64))
                .isInstanceOf(MeteringException.class);

        assertThat(MetricCodeNormalizer.normalize("  ai_tokens  ")).isEqualTo("AI_TOKENS");
    }

    @Test
    void canonicalEventHasherNormalizesPropertyOrderingDecimalsAndUtcInstants() {
        UUID orgId = UUID.fromString("019446a0-1000-7000-8000-000000000001");
        UUID custId = UUID.fromString("019446a0-2000-7000-8000-000000000002");

        var propsA = PropertyValidator.validateAndCanonicalizeProperties(
                Map.of("region", "asia", "endpoint", "/v1/chat", "weight", 1.50), 32, 64, 512);
        var propsB = PropertyValidator.validateAndCanonicalizeProperties(
                Map.of("endpoint", "/v1/chat", "weight", new BigDecimal("1.5"), "region", "asia"), 32, 64, 512);

        String hashA = CanonicalEventHasher.computeHash(
                orgId, custId, "API_REQUESTS", new BigDecimal("10.00"), Instant.parse("2026-12-08T10:30:00Z"), propsA);
        String hashB = CanonicalEventHasher.computeHash(
                orgId, custId, "API_REQUESTS", new BigDecimal("10"), Instant.parse("2026-12-08T16:30:00+06:00"), propsB);
        String hashChangedQty = CanonicalEventHasher.computeHash(
                orgId, custId, "API_REQUESTS", new BigDecimal("11"), Instant.parse("2026-12-08T10:30:00Z"), propsA);

        assertThat(hashA).hasSize(64).isEqualTo(hashB);
        assertThat(hashChangedQty).isNotEqualTo(hashA);
    }

    @Test
    void lateArrivalClassifierEnforcesExact72HourBoundaryAndDistinctTimestamps() {
        MeterFlowIngestionProperties props = new MeterFlowIngestionProperties(
                1000, 2_097_152L, 32, 64, 512,
                Duration.ofMinutes(5), Duration.ofHours(72), Duration.ofDays(180),
                250, false, 500L, 50, 5
        );
        Instant periodClose = Instant.parse("2026-12-01T00:00:00Z");
        BillingPeriodBoundaryProvider boundaryProvider = (org, cust, ts) ->
                ts.isBefore(periodClose) ? Optional.of(periodClose) : Optional.empty();
        LateArrivalClassifier classifier = new LateArrivalClassifier(props, boundaryProvider);

        UUID orgId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        Instant eventTs = Instant.parse("2026-11-30T23:55:00Z");

        // On time before period close
        var onTime = classifier.classify(orgId, custId, eventTs, periodClose.minusSeconds(10));
        assertThat(onTime.lateArrivalStatus()).isEqualTo(LateArrivalStatus.ON_TIME);
        assertThat(onTime.processingStatus()).isEqualTo(ProcessingStatus.PENDING);
        assertThat(onTime.quarantined()).isFalse();

        // Exactly at 72h boundary -> within grace window
        var exactGrace = classifier.classify(orgId, custId, eventTs, periodClose.plus(Duration.ofHours(72)));
        assertThat(exactGrace.lateArrivalStatus()).isEqualTo(LateArrivalStatus.LATE_WITHIN_GRACE);
        assertThat(exactGrace.processingStatus()).isEqualTo(ProcessingStatus.PENDING);
        assertThat(exactGrace.quarantined()).isFalse();

        // 1 second beyond 72h -> quarantined EXPIRED_BEYOND_GRACE
        var beyondGrace = classifier.classify(orgId, custId, eventTs, periodClose.plus(Duration.ofHours(72)).plusSeconds(1));
        assertThat(beyondGrace.lateArrivalStatus()).isEqualTo(LateArrivalStatus.BEYOND_GRACE_WINDOW);
        assertThat(beyondGrace.processingStatus()).isEqualTo(ProcessingStatus.EXPIRED_BEYOND_GRACE);
        assertThat(beyondGrace.quarantined()).isTrue();

        // Event inside open / unresolved period -> PENDING_PERIOD_RESOLUTION
        var unresolved = classifier.classify(orgId, custId, periodClose.plusSeconds(60), periodClose.plusSeconds(120));
        assertThat(unresolved.lateArrivalStatus()).isEqualTo(LateArrivalStatus.PENDING_PERIOD_RESOLUTION);

        // Excessive future skew rejected
        Instant now = Instant.parse("2026-12-08T10:00:00Z");
        assertThatThrownBy(() -> classifier.classify(orgId, custId, now.plus(Duration.ofMinutes(10)), now))
                .isInstanceOf(MeteringException.class)
                .satisfies(e -> assertThat(((MeteringException) e).getErrorCode())
                        .isEqualTo(MeteringErrorCode.EVENT_TIMESTAMP_OUT_OF_RANGE));
    }
}

