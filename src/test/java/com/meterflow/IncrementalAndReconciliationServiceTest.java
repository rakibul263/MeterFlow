package com.meterflow;

import com.meterflow.metering.api.AggregationRevisionReason;
import com.meterflow.metering.api.AggregationRunStatus;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.AggregationWindow;
import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.ProcessingStatus;
import com.meterflow.metering.api.PropertyDataType;
import com.meterflow.metering.api.RecomputeAggregationRequest;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.metering.application.AggregationCacheService;
import com.meterflow.metering.application.AggregationMetrics;
import com.meterflow.metering.application.AggregationQueryAndRecomputationService;
import com.meterflow.metering.application.AggregationTransactionalExecutor;
import com.meterflow.metering.application.IncrementalAggregationService;
import com.meterflow.metering.application.MeterFlowAggregationProperties;
import com.meterflow.metering.application.OrganizationContextResolver;
import com.meterflow.metering.application.RunAuditService;
import com.meterflow.metering.domain.AggregatableUsageRecord;
import com.meterflow.metering.domain.AggregationRun;
import com.meterflow.metering.domain.MetricDefinition;
import com.meterflow.metering.domain.UsageAggregation;
import com.meterflow.metering.infrastructure.AggregationEventProcessingJpaRepository;
import com.meterflow.metering.infrastructure.AggregationRevisionJpaRepository;
import com.meterflow.metering.infrastructure.AggregationRunJpaRepository;
import com.meterflow.metering.infrastructure.JdbcAggregationStore;
import com.meterflow.metering.infrastructure.MetricDefinitionJpaRepository;
import com.meterflow.metering.infrastructure.MetricFilterJpaRepository;
import com.meterflow.metering.infrastructure.UsageAggregationJpaRepository;
import com.meterflow.metering.infrastructure.UsageEventJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests verifying idempotent duplicate event skipping, late-arrival revision increments,
 * read-only reconciliation discrepancy detection, and failure-safe run auditing.
 */
class IncrementalAndReconciliationServiceTest {

    @Test
    void duplicateIncrementalDeliveryDoesNotDoubleCountAndLateEventIncrementsRevision() {
        UUID orgId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID aggId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-08T10:30:00Z");

        var props = new MeterFlowAggregationProperties(
                List.of(WindowGranularity.DAILY), 500, 250, false, 2000L, false, Duration.ofSeconds(60));
        var metricRepo = mock(MetricDefinitionJpaRepository.class);
        var filterRepo = mock(MetricFilterJpaRepository.class);
        var store = mock(JdbcAggregationStore.class);
        var cache = mock(AggregationCacheService.class);
        var aggMetrics = new AggregationMetrics(new SimpleMeterRegistry());
        ClockProvider clock = () -> now;
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

        MetricDefinition metric = new MetricDefinition(
                metricId, orgId, "AI_TOKENS", "AI_TOKENS", "AI Tokens", null, "tokens",
                AggregationType.SUM, null, PropertyDataType.NUMBER, Map.of(), now);

        when(metricRepo.findByIdAndOrganizationId(metricId, orgId)).thenReturn(Optional.of(metric));
        when(metricRepo.findByOrganizationIdAndSourceMetricCodeAndActiveTrue(orgId, "AI_TOKENS"))
                .thenReturn(List.of(metric));
        when(filterRepo.findByMetricDefinitionIdOrderByCreatedAtAsc(metricId)).thenReturn(List.of());

        var window = AggregationWindow.daily(now);
        var lockedExisting = new JdbcAggregationStore.LockedAggregationRow(
                aggId, orgId, custId, metricId, WindowGranularity.DAILY,
                window.windowStart(), window.windowEnd(), AggregationType.SUM,
                new BigDecimal("100"), null, null, 2L,
                now.minusSeconds(120), now.minusSeconds(60), null, null,
                2L, 0L
        );
        when(store.ensureAndLockAggregation(eq(orgId), eq(custId), eq(metricId), eq(WindowGranularity.DAILY),
                eq(window.windowStart()), eq(window.windowEnd()), eq(AggregationType.SUM), eq(0L), any(), eq(now)))
                .thenReturn(new JdbcAggregationStore.EnsureLockResult(lockedExisting, false));

        UUID dupEventId = UUID.randomUUID();
        var dupEvent = new AggregatableUsageRecord(
                dupEventId, orgId, custId, metricId, "AI_TOKENS", new BigDecimal("20"),
                now.minusSeconds(30), now, Map.of(), LateArrivalStatus.ON_TIME, ProcessingStatus.PENDING);

        // Duplicate delivery already in aggregation_event_processing -> claim returns false
        when(store.tryClaimEventContribution(eq(aggId), eq(dupEventId), eq(orgId), eq(metricId),
                any(), any(), any(), eq(3L), eq(now))).thenReturn(false);

        var service = new IncrementalAggregationService(
                props, metricRepo, filterRepo, store, cache, aggMetrics, clock, publisher);
        service.applyEventToWindow(dupEvent, metric, List.of(), List.of(), window, now);

        verify(store, never()).updateAggregation(any(), any(), any(), any(), anyLong(), any(), any(), any(), any(), anyLong(), anyLong(), any(), any());
        verify(store, never()).insertRevision(any(), anyLong(), any(), any(), any(), any(), anyLong(), any(), any(), any());

        // Now deliver a genuine late-within-grace event -> increments 100 -> 120 and logs LATE_EVENT_CORRECTION
        UUID lateEventId = UUID.randomUUID();
        var lateEvent = new AggregatableUsageRecord(
                lateEventId, orgId, custId, metricId, "AI_TOKENS", new BigDecimal("20"),
                now.minusSeconds(300), now, Map.of(), LateArrivalStatus.LATE_WITHIN_GRACE, ProcessingStatus.PENDING);
        when(store.tryClaimEventContribution(eq(aggId), eq(lateEventId), eq(orgId), eq(metricId),
                any(), any(), any(), eq(3L), eq(now))).thenReturn(true);

        service.applyEventToWindow(lateEvent, metric, List.of(), List.of(), window, now);

        verify(store).updateAggregation(
                eq(aggId), eq(new BigDecimal("120")), any(), any(), eq(3L),
                any(), any(), any(), any(), eq(3L), eq(0L), any(), eq(now));
        verify(store).insertRevision(
                eq(aggId), eq(3L), eq(AggregationRevisionReason.LATE_EVENT_CORRECTION),
                eq(new BigDecimal("100")), eq(new BigDecimal("120")), eq(2L), eq(3L),
                eq(lateEventId), any(), eq(now));
    }

    @Test
    void reconciliationDetectsMismatchWithoutOverwritingWhenReadOnlyAndMarksFailedRunOnException() {
        UUID orgId = UUID.randomUUID();
        UUID custId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        UUID aggId = UUID.randomUUID();
        Instant start = Instant.parse("2026-12-08T00:00:00Z");
        Instant end = Instant.parse("2026-12-09T00:00:00Z");

        var props = new MeterFlowAggregationProperties(
                List.of(WindowGranularity.DAILY), 500, 250, false, 2000L, false, Duration.ofSeconds(60));
        var filterRepo = mock(MetricFilterJpaRepository.class);
        var aggRepo = mock(UsageAggregationJpaRepository.class);
        var store = mock(JdbcAggregationStore.class);
        var cache = mock(AggregationCacheService.class);
        var aggMetrics = new AggregationMetrics(new SimpleMeterRegistry());

        MetricDefinition metric = new MetricDefinition(
                metricId, orgId, "API_REQUESTS", "API_REQUESTS", "API Requests", null,
                "requests", AggregationType.COUNT, null, null, Map.of(), start);

        UsageAggregation tamperedExisting = mock(UsageAggregation.class);
        when(tamperedExisting.getId()).thenReturn(aggId);
        when(tamperedExisting.getAggregatedValue()).thenReturn(new BigDecimal("99"));
        when(tamperedExisting.getEventCount()).thenReturn(99L);

        when(aggRepo.findByOrganizationIdAndCustomerIdAndMetricDefinitionIdAndGranularityAndWindowStartAndWindowEndAndAggregationType(
                orgId, custId, metricId, WindowGranularity.DAILY, start, end, AggregationType.COUNT))
                .thenReturn(Optional.of(tamperedExisting));
        when(filterRepo.findByMetricDefinitionIdOrderByCreatedAtAsc(metricId)).thenReturn(List.of());

        when(store.fetchWindowEventsPage(eq(orgId), eq(custId), eq(metricId), eq("API_REQUESTS"),
                eq(start), eq(end), any(), any(), eq(500)))
                .thenReturn(List.of(
                        new AggregatableUsageRecord(UUID.randomUUID(), orgId, custId, metricId, "API_REQUESTS",
                                BigDecimal.ONE, start.plusSeconds(10), start.plusSeconds(11), Map.of(),
                                LateArrivalStatus.ON_TIME, ProcessingStatus.PROCESSED),
                        new AggregatableUsageRecord(UUID.randomUUID(), orgId, custId, metricId, "API_REQUESTS",
                                BigDecimal.ONE, start.plusSeconds(20), start.plusSeconds(21), Map.of(),
                                LateArrivalStatus.ON_TIME, ProcessingStatus.PROCESSED)
                ));

        var executor = new AggregationTransactionalExecutor(
                props, filterRepo, aggRepo, store, cache, aggMetrics, () -> end,
                mock(ApplicationEventPublisher.class), mock(jakarta.persistence.EntityManager.class));

        var outcome = executor.execute(
                UUID.randomUUID(), orgId, custId, metric,
                new AggregationWindow(WindowGranularity.DAILY, start, end),
                true, false);

        assertThat(outcome.mismatches()).hasSize(1);
        assertThat(outcome.mismatches().get(0).existingValue()).isEqualByComparingTo("99");
        assertThat(outcome.mismatches().get(0).recomputedValue()).isEqualByComparingTo("2");
        assertThat(outcome.mismatches().get(0).corrected()).isFalse();
        verify(store, never()).clearStateForAtomicRecompute(any());

        // Verify failure marks run FAILED and rethrows without partial publication
        var metricRepo = mock(MetricDefinitionJpaRepository.class);
        when(metricRepo.findByIdAndOrganizationId(metricId, orgId)).thenReturn(Optional.of(metric));
        var failingExecutor = mock(AggregationTransactionalExecutor.class);
        when(failingExecutor.execute(any(), any(), any(), any(), any(), eq(false), eq(true)))
                .thenThrow(new IllegalStateException("Simulated recompute DB outage"));
        var runAuditService = mock(RunAuditService.class);
        UUID runId = UUID.randomUUID();
        var runningRun = new AggregationRun(runId, orgId, com.meterflow.metering.api.AggregationRunType.RECOMPUTATION,
                custId, metricId, WindowGranularity.DAILY, start, end, start);
        when(runAuditService.startRun(any(), any(), any(), any(), any(), any(), any())).thenReturn(runningRun);

        var service = new AggregationQueryAndRecomputationService(
                mock(OrganizationContextResolver.class), metricRepo, aggRepo,
                mock(AggregationRevisionJpaRepository.class), mock(AggregationEventProcessingJpaRepository.class),
                mock(UsageEventJpaRepository.class), mock(AggregationRunJpaRepository.class),
                failingExecutor, runAuditService, cache, aggMetrics);

        assertThatThrownBy(() -> service.executeRunForOrganization(
                orgId, custId, metricId, new AggregationWindow(WindowGranularity.DAILY, start, end), false, true))
                .isInstanceOf(IllegalStateException.class);

        verify(runAuditService).failRun(runId, "Simulated recompute DB outage");
    }
}
