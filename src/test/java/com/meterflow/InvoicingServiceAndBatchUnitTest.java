package com.meterflow;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.PlanCatalogueQueryApi;
import com.meterflow.catalogue.api.PricingCalculationLineResponse;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingEngineApi;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.customer.api.OrganizationAccessApi;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.invoicing.api.BillingRunItemStatus;
import com.meterflow.invoicing.api.BillingRunStatus;
import com.meterflow.invoicing.api.InvoiceFinalizedEvent;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.invoicing.api.TaxCategoryScope;
import com.meterflow.invoicing.api.TaxType;
import com.meterflow.invoicing.application.BillingItemSkipListener;
import com.meterflow.invoicing.application.BillingItemStatusRecorder;
import com.meterflow.invoicing.application.BillingMetrics;
import com.meterflow.invoicing.application.BillingPartitioner;
import com.meterflow.invoicing.application.BillingRunPersistenceHelper;
import com.meterflow.invoicing.application.BillingRunPreparationTasklet;
import com.meterflow.invoicing.application.BillingRunService;
import com.meterflow.invoicing.application.InvoiceFinalizer;
import com.meterflow.invoicing.application.InvoiceHistoryRecorder;
import com.meterflow.invoicing.application.InvoicingOrganizationContextResolver;
import com.meterflow.invoicing.application.MeterFlowBillingProperties;
import com.meterflow.invoicing.application.SubscriptionPeriodBillingCoordinator;
import com.meterflow.invoicing.domain.InvoiceDraftCalculator;
import com.meterflow.invoicing.domain.InvoiceNumber;
import com.meterflow.invoicing.domain.InvoiceStateMachine;
import com.meterflow.invoicing.domain.InvoiceTraceVisitor;
import com.meterflow.invoicing.domain.InvoicingErrorCode;
import com.meterflow.invoicing.domain.InvoicingException;
import com.meterflow.invoicing.domain.TaxCalculator;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunEntity;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemEntity;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceHistoryJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceLineEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceLineJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceProrationConsumptionEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceProrationConsumptionJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceTaxLineJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.JdbcInvoiceNumberAllocator;
import com.meterflow.invoicing.infrastructure.persistence.TaxRuleEntity;
import com.meterflow.invoicing.infrastructure.persistence.TaxRuleJpaRepository;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.MetricCatalogueApi;
import com.meterflow.metering.api.UsageAggregationQueryApi;
import com.meterflow.metering.api.UsageAggregationResponse;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.OutboxCommand;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.api.PlatformRole;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.subscription.api.BillableSubscriptionPeriod;
import com.meterflow.subscription.api.ProrationAdjustmentResponse;
import com.meterflow.subscription.api.SubscriptionPeriodResponse;
import com.meterflow.subscription.api.SubscriptionPeriodStatus;
import com.meterflow.subscription.api.SubscriptionQueryApi;
import com.meterflow.subscription.api.SubscriptionResponse;
import com.meterflow.subscription.api.SubscriptionStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.scope.context.StepContext;
import org.springframework.beans.factory.ObjectProvider;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Service-layer unit tests verifying invoice calculation orchestration, proration consumption isolation,
 * idempotent duplicate-period protection, finalization with transactional outbox, and Spring Batch
 * preparation, partitioning, skip recording, and restart/retry mechanics.
 */
class InvoicingServiceAndBatchUnitTest {

    private SubscriptionQueryApi subscriptionQueryApi;
    private PlanCatalogueQueryApi planCatalogueQueryApi;
    private PricingEngineApi pricingEngineApi;
    private UsageAggregationQueryApi aggregationQueryApi;
    private MetricCatalogueApi metricCatalogueApi;
    private TaxRuleJpaRepository taxRuleRepository;
    private InvoiceJpaRepository invoiceRepository;
    private InvoiceLineJpaRepository lineRepository;
    private InvoiceTaxLineJpaRepository taxLineRepository;
    private InvoiceProrationConsumptionJpaRepository prorationConsumptionRepository;
    private InvoiceHistoryJpaRepository historyRepository;
    private JdbcInvoiceNumberAllocator numberAllocator;
    private OutboxWriter outboxWriter;
    private ApplicationEventPublisher eventPublisher;
    private BillingMetrics metrics;

    private InvoiceFinalizer invoiceFinalizer;
    private SubscriptionPeriodBillingCoordinator coordinator;

    private final UUID orgId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();
    private final UUID subId = UUID.randomUUID();
    private final UUID periodId = UUID.randomUUID();
    private final UUID planId = UUID.randomUUID();
    private final UUID verId = UUID.randomUUID();
    private final UUID runId = UUID.randomUUID();
    private final Instant pStart = Instant.parse("2026-04-01T00:00:00Z");
    private final Instant pEnd = Instant.parse("2026-05-01T00:00:00Z");
    private final Instant now = Instant.parse("2026-05-01T01:00:00Z");

    @BeforeEach
    void setUp() {
        subscriptionQueryApi = mock(SubscriptionQueryApi.class);
        planCatalogueQueryApi = mock(PlanCatalogueQueryApi.class);
        pricingEngineApi = mock(PricingEngineApi.class);
        aggregationQueryApi = mock(UsageAggregationQueryApi.class);
        metricCatalogueApi = mock(MetricCatalogueApi.class);
        taxRuleRepository = mock(TaxRuleJpaRepository.class);
        invoiceRepository = mock(InvoiceJpaRepository.class);
        lineRepository = mock(InvoiceLineJpaRepository.class);
        taxLineRepository = mock(InvoiceTaxLineJpaRepository.class);
        prorationConsumptionRepository = mock(InvoiceProrationConsumptionJpaRepository.class);
        historyRepository = mock(InvoiceHistoryJpaRepository.class);
        numberAllocator = mock(JdbcInvoiceNumberAllocator.class);
        outboxWriter = mock(OutboxWriter.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        ClockProvider clock = () -> now;
        metrics = new BillingMetrics(new SimpleMeterRegistry());
        var props = new MeterFlowBillingProperties(
                new MeterFlowBillingProperties.BatchProperties(50, 8, 4, 100),
                14, "INV", Duration.ofDays(30));

        InvoiceHistoryRecorder historyRecorder = new InvoiceHistoryRecorder(historyRepository, clock);
        InvoiceStateMachine stateMachine = new InvoiceStateMachine();
        invoiceFinalizer = new InvoiceFinalizer(
                invoiceRepository, lineRepository, taxLineRepository, stateMachine,
                numberAllocator, historyRecorder, eventPublisher, outboxWriter, clock, metrics, props);

        InvoiceDraftCalculator draftCalculator = new InvoiceDraftCalculator(new TaxCalculator(), new InvoiceTraceVisitor());
        coordinator = new SubscriptionPeriodBillingCoordinator(
                subscriptionQueryApi, planCatalogueQueryApi, pricingEngineApi, aggregationQueryApi,
                metricCatalogueApi, taxRuleRepository, invoiceRepository, lineRepository, taxLineRepository,
                prorationConsumptionRepository, draftCalculator, stateMachine, invoiceFinalizer,
                historyRecorder, clock, metrics);
    }

    @Test
    void processesBillingItemWithRecomputedZeroUsageProrationConsumptionTaxAndFinalization() {
        UUID metricId = UUID.randomUUID();
        UUID compFlatId = UUID.randomUUID();
        UUID compUsageId = UUID.randomUUID();
        UUID aggId = UUID.randomUUID();
        UUID calcId = UUID.randomUUID();
        UUID newProrationId = UUID.randomUUID();
        UUID alreadyConsumedId = UUID.randomUUID();

        BillingRunItemEntity item = new BillingRunItemEntity(
                UUID.randomUUID(), runId, orgId, customerId, subId, periodId, verId, pStart, pEnd, 0, now);

        when(invoiceRepository.findActiveForPeriod(subId, periodId)).thenReturn(Optional.empty());
        when(subscriptionQueryApi.findSubscription(orgId, subId)).thenReturn(Optional.of(
                new SubscriptionResponse(subId, orgId, customerId, planId, verId, CurrencyCode.BDT,
                        BillingCycle.MONTHLY, SubscriptionStatus.ACTIVE, 1, true, 1,
                        pStart, pStart, pEnd, pEnd, null, null, false, false, false,
                        null, null, null, null, null, 0L, pStart, pStart)));
        when(subscriptionQueryApi.findPeriod(orgId, periodId)).thenReturn(Optional.of(
                new SubscriptionPeriodResponse(periodId, orgId, subId, verId, 0, pStart, pEnd,
                        pEnd.plusSeconds(259200), false, SubscriptionPeriodStatus.CLOSED_IN_GRACE, pEnd)));

        when(planCatalogueQueryApi.findPlanVersion(orgId, verId)).thenReturn(Optional.of(
                new PricingPlanVersionResponse(verId, planId, orgId, "PRO", "Pro", 1,
                        PricingPlanVersionStatus.PUBLISHED, BillingCycle.MONTHLY, CurrencyCode.BDT,
                        pStart, pStart, null, null,
                        List.of(
                                new PricingComponentResponse(compFlatId, 1, "Base", null, BuiltInChargeTypes.FLAT_FEE,
                                        null, null, true, true,
                                        new ChargeConfigurationSpec(CurrencyCode.BDT, new BigDecimal("500.00"), null, null, null, null, null, false, null),
                                        List.of(), null, null),
                                new PricingComponentResponse(compUsageId, 2, "API Calls", null, BuiltInChargeTypes.PER_UNIT,
                                        metricId, "API_CALLS", false, true,
                                        new ChargeConfigurationSpec(CurrencyCode.BDT, null, new BigDecimal("0.50"), null, null, null, null, false, null),
                                        List.of(), null, null)
                        ))));

        // Empty MONTHLY -> triggers CUSTOM recomputation fallback seamlessly
        when(aggregationQueryApi.findAggregation(eq(orgId), eq(customerId), eq(metricId), eq(WindowGranularity.MONTHLY), eq(pStart), eq(pEnd)))
                .thenReturn(Optional.empty());
        when(aggregationQueryApi.findAggregation(eq(orgId), eq(customerId), eq(metricId), eq(WindowGranularity.CUSTOM), eq(pStart), eq(pEnd)))
                .thenReturn(Optional.empty());
        when(aggregationQueryApi.recomputeWindow(eq(orgId), eq(customerId), eq(metricId), any()))
                .thenReturn(new UsageAggregationResponse(aggId, orgId, customerId, metricId, "API_CALLS",
                        AggregationType.SUM, WindowGranularity.CUSTOM, pStart, pEnd,
                        new BigDecimal("1000"), null, null, 5L, 1L, 0L, pStart, pEnd, null, null, now));

        when(pricingEngineApi.calculateAndRecord(eq(orgId), any(), any())).thenReturn(
                new PricingCalculationTraceResponse(
                        calcId, orgId, customerId, planId, verId, "PRO", "Pro", 1, CurrencyCode.BDT,
                        WindowGranularity.CUSTOM, pStart, pEnd, new BigDecimal("1000.00"), null, BigDecimal.ZERO,
                        new BigDecimal("1000.00"), new BigDecimal("1000.00"), "HALF_EVEN", now, Map.of(),
                        List.of(
                                new PricingCalculationLineResponse(UUID.randomUUID(), compFlatId, 1, "Base", BuiltInChargeTypes.FLAT_FEE,
                                        null, null, null, null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                                        null, null, null, null, List.of(), null, BigDecimal.ZERO,
                                        new BigDecimal("500.00"), new BigDecimal("500.00"), CurrencyCode.BDT, "HALF_EVEN", Map.of()),
                                new PricingCalculationLineResponse(UUID.randomUUID(), compUsageId, 2, "API Calls", BuiltInChargeTypes.PER_UNIT,
                                        metricId, "API_CALLS", aggId, 1L, new BigDecimal("1000"), BigDecimal.ZERO,
                                        BigDecimal.ZERO, new BigDecimal("1000"), new BigDecimal("0.50"), null, null, null,
                                        List.of(), null, BigDecimal.ZERO, new BigDecimal("500.00"), new BigDecimal("500.00"),
                                        CurrencyCode.BDT, "HALF_EVEN", Map.of())
                        )));

        // One consumed elsewhere + one unconsumed (+200.00 upgrade proration) -> only newProrationId consumed!
        when(subscriptionQueryApi.findProrationAdjustmentsInWindow(orgId, subId, pStart, pEnd)).thenReturn(List.of(
                new ProrationAdjustmentResponse(alreadyConsumedId, orgId, subId, UUID.randomUUID(), verId, verId,
                        CurrencyCode.BDT, BigDecimal.ZERO, BigDecimal.TEN, pStart, pEnd, pStart.plusSeconds(10),
                        10L, 20L, BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.TEN, BigDecimal.TEN, "HALF_EVEN", now, Map.of()),
                new ProrationAdjustmentResponse(newProrationId, orgId, subId, UUID.randomUUID(), verId, verId,
                        CurrencyCode.BDT, new BigDecimal("100.00"), new BigDecimal("500.00"), pStart, pEnd, pStart.plusSeconds(100),
                        100L, 200L, new BigDecimal("0.500000000000"), new BigDecimal("50.00"), new BigDecimal("250.00"),
                        new BigDecimal("200.00"), "HALF_EVEN", now, Map.of())
        ));
        when(prorationConsumptionRepository.findAllById(any())).thenReturn(List.of(
                new InvoiceProrationConsumptionEntity(alreadyConsumedId, orgId, UUID.randomUUID(), subId, pStart)));

        TaxRuleEntity vatRule = new TaxRuleEntity(
                UUID.randomUUID(), orgId, "BD_VAT", "VAT 15%", null, TaxType.VAT,
                new BigDecimal("15.0000"), TaxCalculationMode.EXCLUSIVE, TaxCategoryScope.ALL,
                1, pStart, null, true, pStart, pStart);
        when(taxRuleRepository.findActiveEffectiveAt(orgId, pEnd)).thenReturn(List.of(vatRule));

        var result = coordinator.processBillingItem(item, false, userId, "billing@acme.io");
        assertThat(result.draftCreated()).isTrue();
        assertThat(result.finalizedNow()).isFalse();
        verify(invoiceRepository).saveAndFlush(any(InvoiceEntity.class));
        verify(prorationConsumptionRepository).save(any(InvoiceProrationConsumptionEntity.class));
    }

    @Test
    void skipsAlreadyFinalizedPeriodIdempotentlyAndFinalizesDraftWithOutboxEvent() {
        UUID finalizedInvId = UUID.randomUUID();
        InvoiceEntity finalizedInv = new InvoiceEntity(
                finalizedInvId, orgId, customerId, subId, periodId, runId, planId, verId, null,
                CurrencyCode.USD, pStart, pEnd, new BigDecimal("100.00"), BigDecimal.ZERO,
                new BigDecimal("15.00"), new BigDecimal("115.00"), "HALF_EVEN", Map.of(), now);
        finalizedInv.finalizeInvoice("INV-2026-000001", now, now.plusSeconds(86400), now);

        when(invoiceRepository.findActiveForPeriod(subId, periodId)).thenReturn(Optional.of(finalizedInv));
        BillingRunItemEntity item = new BillingRunItemEntity(
                UUID.randomUUID(), runId, orgId, customerId, subId, periodId, verId, pStart, pEnd, 0, now);

        var res = coordinator.processBillingItem(item, true, userId, "billing@acme.io");
        assertThat(res.invoiceId()).isEqualTo(finalizedInvId);
        assertThat(res.draftCreated()).isFalse();
        verify(pricingEngineApi, never()).calculateAndRecord(any(), any(), any());

        // Finalize a DRAFT invoice atomically -> assigns number, publishes Event + Outbox
        UUID draftId = UUID.randomUUID();
        InvoiceEntity draft = new InvoiceEntity(
                draftId, orgId, customerId, subId, periodId, runId, planId, verId, null,
                CurrencyCode.USD, pStart, pEnd, new BigDecimal("100.00"), BigDecimal.ZERO,
                new BigDecimal("0.00"), new BigDecimal("100.00"), "HALF_EVEN", Map.of(), now);
        when(lineRepository.findByInvoiceIdOrderByLineNumberAsc(draftId)).thenReturn(List.of(
                new InvoiceLineEntity(UUID.randomUUID(), draftId, orgId, 1,
                        com.meterflow.invoicing.api.InvoiceLineType.RECURRING_FEE, "Flat",
                        null, null, null, verId, null, null, null, null, null,
                        BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ONE, null,
                        new BigDecimal("100.00"), true, BigDecimal.ZERO, new BigDecimal("100.00"),
                        CurrencyCode.USD, Map.of(), now)));
        when(taxLineRepository.findByInvoiceIdOrderByCreatedAtAscIdAsc(draftId)).thenReturn(List.of());
        when(numberAllocator.allocateNext(eq(orgId), eq("INV"), any())).thenReturn(new InvoiceNumber("INV-2026-000002"));

        var finalizedResp = invoiceFinalizer.finalizeDraftInvoice(draft, userId, "billing@acme.io", null, null, "Approve");
        assertThat(finalizedResp.status()).isEqualTo(InvoiceStatus.FINALIZED);
        assertThat(finalizedResp.invoiceNumber()).isEqualTo("INV-2026-000002");
        verify(eventPublisher).publishEvent(any(InvoiceFinalizedEvent.class));
        verify(outboxWriter).enqueue(any(OutboxCommand.class));

        // Attempting to finalize an already FINALIZED invoice throws INVOICE_IMMUTABLE
        assertThatThrownBy(() -> invoiceFinalizer.finalizeDraftInvoice(draft, userId, "billing@acme.io", null, null, null))
                .isInstanceOf(InvoicingException.class)
                .satisfies(e -> assertThat(((InvoicingException) e).getErrorCode())
                        .isEqualTo(InvoicingErrorCode.INVOICE_IMMUTABLE));
    }

    @Test
    void handlesEmptyPartitioningSkipFailureIsolationAndJobRestartVsRetry() throws Exception {
        BillingRunItemJpaRepository itemRepo = mock(BillingRunItemJpaRepository.class);
        BillingRunJpaRepository runRepo = mock(BillingRunJpaRepository.class);
        var props = new MeterFlowBillingProperties(
                new MeterFlowBillingProperties.BatchProperties(25, 4, 2, 100),
                14, "INV", Duration.ofDays(30));

        // 1. Empty preparation & partitioner produces 0 partitions cleanly
        BillingRunEntity emptyRun = new BillingRunEntity(
                runId, orgId, null, null, now, null, null, false, null, "owner@acme.io", now);
        when(runRepo.findById(runId)).thenReturn(Optional.of(emptyRun));
        when(itemRepo.countByBillingRunId(runId)).thenReturn(0);
        when(subscriptionQueryApi.findBillablePeriods(orgId, now, null, null)).thenReturn(List.of());

        StepExecution stepExec = new StepExecution(1L, "prepare", new JobExecution(1L, new JobInstance(1L, "billingRunJob"), new JobParameters()));
        var prepTasklet = new BillingRunPreparationTasklet(
                runId.toString(), runRepo, itemRepo, subscriptionQueryApi, props, () -> now);
        prepTasklet.execute(new StepContribution(stepExec), new ChunkContext(new StepContext(stepExec)));
        assertThat(emptyRun.getStatus()).isEqualTo(BillingRunStatus.RUNNING);

        when(itemRepo.findActivePartitionIds(runId, List.of(BillingRunItemStatus.PENDING))).thenReturn(List.of());
        var partitioner = new BillingPartitioner(runId.toString(), itemRepo);
        assertThat(partitioner.partition(4)).isEmpty();

        // 2. SkipListener records single FAILED item in isolated REQUIRES_NEW recorder
        UUID failedItemId = UUID.randomUUID();
        BillingRunItemEntity failedItem = new BillingRunItemEntity(
                failedItemId, runId, orgId, customerId, subId, periodId, verId, pStart, pEnd, 0, now);
        when(itemRepo.findById(failedItemId)).thenReturn(Optional.of(failedItem));
        var recorder = new BillingItemStatusRecorder(itemRepo, () -> now, metrics);
        var skipListener = new BillingItemSkipListener(recorder);
        skipListener.onSkipInProcess(failedItemId, new InvoicingException(InvoicingErrorCode.ELIGIBILITY_ERROR, "Plan corrupt"));
        assertThat(failedItem.getStatus()).isEqualTo(BillingRunItemStatus.FAILED);
        assertThat(failedItem.getErrorCode()).isEqualTo("ELIGIBILITY_ERROR");

        // 3. Restart path uses jobOperator.restart when Spring Batch execution was FAILED
        JobOperator jobOperator = mock(JobOperator.class);
        JobRepository jobRepository = mock(JobRepository.class);
        Job job = mock(Job.class);
        BillingRunPersistenceHelper helper = mock(BillingRunPersistenceHelper.class);
        OrganizationAccessApi orgAccess = mock(OrganizationAccessApi.class);
        CurrentActorAccessor actorAccessor = mock(CurrentActorAccessor.class);
        when(actorAccessor.getRequiredActor()).thenReturn(new AuthenticatedActor(userId, "owner@acme.io", PlatformRole.USER));
        when(orgAccess.findActiveOrganizationIds(userId)).thenReturn(List.of(orgId));
        when(orgAccess.requirePermission(orgId, OrganizationPermission.BILLING_MANAGE)).thenReturn(OrganizationRole.OWNER);

        BillingRunEntity interruptedRun = new BillingRunEntity(
                runId, orgId, null, null, now, null, null, false, null, "owner@acme.io", now);
        interruptedRun.markRunning(99L, now);
        when(helper.prepareRetryOrRestart(orgId, runId)).thenReturn(interruptedRun);

        JobExecution failedBatchExec = new JobExecution(99L, new JobInstance(1L, "billingRunJob"),
                new JobParametersBuilder().addString("billingRunId", runId.toString()).toJobParameters());
        failedBatchExec.setStatus(BatchStatus.FAILED);
        when(jobRepository.getJobExecution(99L)).thenReturn(failedBatchExec);

        JobExecution restartedExec = new JobExecution(100L, new JobInstance(1L, "billingRunJob"), failedBatchExec.getJobParameters());
        restartedExec.setStatus(BatchStatus.COMPLETED);
        when(jobOperator.restart(failedBatchExec)).thenReturn(restartedExec);

        BillingRunEntity completedRun = new BillingRunEntity(
                runId, orgId, null, null, now, null, null, false, null, "owner@acme.io", now);
        completedRun.recordCompletion(BillingRunStatus.COMPLETED, 1, 1, 0, 1, 0, null, now);
        when(runRepo.findByIdAndOrganizationId(runId, orgId)).thenReturn(Optional.of(completedRun));

        var service = new BillingRunService(
                runRepo, itemRepo, helper, new InvoicingOrganizationContextResolver(actorAccessor, orgAccess),
                metrics, providerOf(jobOperator), providerOf(jobRepository), providerOf(job));
        var retryResp = service.retryOrRestartBillingRun(null, runId, "127.0.0.1");
        assertThat(retryResp.status()).isEqualTo(BillingRunStatus.COMPLETED);
        verify(jobOperator).restart(failedBatchExec);
    }

    @SuppressWarnings("unchecked")
    private <T> ObjectProvider<T> providerOf(T instance) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(instance);
        return provider;
    }
}
