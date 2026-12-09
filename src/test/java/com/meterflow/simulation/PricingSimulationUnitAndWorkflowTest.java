package com.meterflow.simulation;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.catalogue.api.BuiltInChargeTypes;
import com.meterflow.catalogue.api.ChargeConfigurationSpec;
import com.meterflow.catalogue.api.FreeAllowanceSpec;
import com.meterflow.catalogue.api.MinimumCommitmentScope;
import com.meterflow.catalogue.api.MinimumCommitmentSpec;
import com.meterflow.catalogue.api.PackageRoundingPolicy;
import com.meterflow.catalogue.api.PlanCatalogueQueryApi;
import com.meterflow.catalogue.api.PricingCalculationLineResponse;
import com.meterflow.catalogue.api.PricingCalculationTraceResponse;
import com.meterflow.catalogue.api.PricingComponentResponse;
import com.meterflow.catalogue.api.PricingEngineApi;
import com.meterflow.catalogue.api.PricingPlanVersionResponse;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.catalogue.api.TierAllocationTrace;
import com.meterflow.catalogue.api.TierSpec;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.invoicing.api.EstimatedTaxLineResponse;
import com.meterflow.invoicing.api.InvoiceLineResponse;
import com.meterflow.invoicing.api.InvoiceLineType;
import com.meterflow.invoicing.api.InvoiceQueryApi;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.invoicing.api.InvoiceStatus;
import com.meterflow.invoicing.api.InvoiceTaxLineResponse;
import com.meterflow.invoicing.api.InvoiceTraceResponse;
import com.meterflow.invoicing.api.TaxCalculationMode;
import com.meterflow.invoicing.api.TaxCategoryScope;
import com.meterflow.invoicing.api.TaxEstimateResponse;
import com.meterflow.invoicing.api.TaxEstimationApi;
import com.meterflow.invoicing.api.TaxType;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.MetricCatalogueApi;
import com.meterflow.metering.api.MetricResponse;
import com.meterflow.metering.api.MetricStatus;
import com.meterflow.metering.api.UsageAggregationQueryApi;
import com.meterflow.metering.api.UsageAggregationResponse;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.shared.api.AuditRecorder;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.shared.domain.Money;
import com.meterflow.simulation.api.CreatePricingSimulationRequest;
import com.meterflow.simulation.api.SimulationComparisonBasis;
import com.meterflow.simulation.api.SimulationStatus;
import com.meterflow.simulation.application.MeterFlowSimulationProperties;
import com.meterflow.simulation.application.PricingSimulationService;
import com.meterflow.simulation.application.SimulationMetrics;
import com.meterflow.simulation.application.SimulationOrganizationContextResolver;
import com.meterflow.simulation.domain.PricingRuleExplainer;
import com.meterflow.simulation.domain.SimulationComparisonCalculator;
import com.meterflow.simulation.domain.SimulationErrorCode;
import com.meterflow.simulation.domain.SimulationException;
import com.meterflow.simulation.infrastructure.persistence.PricingSimulationEntity;
import com.meterflow.simulation.infrastructure.persistence.PricingSimulationJpaRepository;
import com.meterflow.simulation.infrastructure.persistence.PricingSimulationLineJpaRepository;
import com.meterflow.subscription.api.SubscriptionQueryApi;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PricingSimulationUnitAndWorkflowTest {

    @Mock private SimulationOrganizationContextResolver contextResolver;
    @Mock private AuditRecorder auditRecorder;
    @Mock private InvoiceQueryApi invoiceQueryApi;
    @Mock private SubscriptionQueryApi subscriptionQueryApi;
    @Mock private PlanCatalogueQueryApi planCatalogueQueryApi;
    @Mock private PricingEngineApi pricingEngineApi;
    @Mock private UsageAggregationQueryApi aggregationQueryApi;
    @Mock private MetricCatalogueApi metricCatalogueApi;
    @Mock private TaxEstimationApi taxEstimationApi;
    @Mock private PricingSimulationJpaRepository simulationRepository;
    @Mock private PricingSimulationLineJpaRepository simulationLineRepository;

    private final Instant now = Instant.parse("2026-10-05T12:00:00Z");
    private final Instant pStart = Instant.parse("2026-09-01T00:00:00Z");
    private final Instant pEnd = Instant.parse("2026-10-01T00:00:00Z");
    private final ClockProvider clockProvider = () -> now;

    private final SimulationComparisonCalculator calculator = new SimulationComparisonCalculator();
    private final PricingRuleExplainer explainer = new PricingRuleExplainer();
    private final MeterFlowSimulationProperties properties =
            new MeterFlowSimulationProperties("v1", false, 100);

    private PricingSimulationService simulationService;

    private UUID orgId;
    private UUID userId;
    private UUID customerId;
    private UUID subId;
    private UUID periodId;
    private UUID invoiceId;
    private UUID metricApiId;
    private UUID metricTokenId;
    private UUID origPlanId;
    private UUID origVerId;
    private UUID altPlanId;
    private UUID altVerId;
    private UUID aggApiId;
    private UUID aggTokenId;

    @BeforeEach
    void setUp() {
        SimulationMetrics metrics = new SimulationMetrics(new SimpleMeterRegistry());
        simulationService = new PricingSimulationService(
                contextResolver, properties, clockProvider, auditRecorder,
                invoiceQueryApi, subscriptionQueryApi, planCatalogueQueryApi,
                pricingEngineApi, aggregationQueryApi, metricCatalogueApi,
                taxEstimationApi, calculator, explainer,
                simulationRepository, simulationLineRepository, metrics
        );

        orgId = UUID.randomUUID();
        userId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        subId = UUID.randomUUID();
        periodId = UUID.randomUUID();
        invoiceId = UUID.randomUUID();
        metricApiId = UUID.randomUUID();
        metricTokenId = UUID.randomUUID();
        origPlanId = UUID.randomUUID();
        origVerId = UUID.randomUUID();
        altPlanId = UUID.randomUUID();
        altVerId = UUID.randomUUID();
        aggApiId = UUID.randomUUID();
        aggTokenId = UUID.randomUUID();

        lenient().when(contextResolver.resolveAndAuthorize(orgId.toString(), OrganizationPermission.BILLING_MANAGE))
                .thenReturn(new SimulationOrganizationContextResolver.AuthorizedTenant(
                        orgId, userId, "BILLING_ADMIN", "billing@acme.io"));
    }

    @Test
    void comparesFinalizedInvoiceAgainstGraduatedAlternativePlanWithTaxAndExplainabilityLines() {
        InvoiceTraceResponse origTrace = buildSampleInvoiceTrace(
                InvoiceStatus.FINALIZED,
                new BigDecimal("50.0000"),
                new BigDecimal("100.0000"),
                new BigDecimal("0.0000"),
                new BigDecimal("22.5000"),
                TaxCalculationMode.EXCLUSIVE,
                1L
        );
        PricingPlanVersionResponse origPlanVer = buildStarterPlanVersion();
        PricingPlanVersionResponse altPlanVer = buildGrowthPlanVersion(PricingPlanVersionStatus.PUBLISHED, CurrencyCode.USD);

        UsageAggregationResponse apiAgg = new UsageAggregationResponse(
                aggApiId, orgId, customerId, metricApiId, "API_CALLS", AggregationType.COUNT,
                WindowGranularity.MONTHLY, pStart, pEnd, new BigDecimal("25000.000000"),
                null, null, 25000L, 1L, 1L, pStart, pEnd, pEnd, UUID.randomUUID(), pEnd);
        UsageAggregationResponse tokenAgg = new UsageAggregationResponse(
                aggTokenId, orgId, customerId, metricTokenId, "AI_TOKENS", AggregationType.SUM,
                WindowGranularity.MONTHLY, pStart, pEnd, new BigDecimal("100000.000000"),
                null, null, 100L, 1L, 1L, pStart, pEnd, pEnd, UUID.randomUUID(), pEnd);

        when(invoiceQueryApi.findInvoiceTrace(orgId, invoiceId)).thenReturn(Optional.of(origTrace));
        when(planCatalogueQueryApi.findPlanVersion(orgId, origVerId)).thenReturn(Optional.of(origPlanVer));
        when(planCatalogueQueryApi.findPlanVersion(orgId, altVerId)).thenReturn(Optional.of(altPlanVer));
        when(metricCatalogueApi.findByOrganizationAndId(orgId, metricApiId)).thenReturn(Optional.of(metricDto(metricApiId, "API_CALLS", "API Calls")));
        when(metricCatalogueApi.findByOrganizationAndId(orgId, metricTokenId)).thenReturn(Optional.of(metricDto(metricTokenId, "AI_TOKENS", "AI Tokens")));
        when(aggregationQueryApi.findAggregation(orgId, customerId, metricApiId, WindowGranularity.MONTHLY, pStart, pEnd))
                .thenReturn(Optional.of(apiAgg));
        when(aggregationQueryApi.findAggregation(orgId, customerId, metricTokenId, WindowGranularity.MONTHLY, pStart, pEnd))
                .thenReturn(Optional.of(tokenAgg));

        // Alternative calculation: flat $90 + graduated API tiers $30 + package tokens $20 = $140 pre-tax vs $150 original
        UUID altFlatCompId = altPlanVer.components().get(0).id();
        UUID altApiCompId = altPlanVer.components().get(1).id();
        UUID altTokCompId = altPlanVer.components().get(2).id();
        PricingCalculationTraceResponse simTrace = new PricingCalculationTraceResponse(
                UUID.randomUUID(), orgId, customerId, altPlanId, altVerId, "GROWTH", "Growth Plan", 1,
                CurrencyCode.USD, WindowGranularity.MONTHLY, pStart, pEnd,
                new BigDecimal("140.0000"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("140.0000"), new BigDecimal("140.0000"), "HALF_EVEN", now,
                Map.of(),
                List.of(
                        new PricingCalculationLineResponse(UUID.randomUUID(), altFlatCompId, 1, "Platform Base Fee",
                                BuiltInChargeTypes.FLAT_FEE, null, null, null, null,
                                BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE,
                                new BigDecimal("90.0000"), null, null, null, List.of(), null, BigDecimal.ZERO,
                                new BigDecimal("90.0000"), new BigDecimal("90.0000"), CurrencyCode.USD, "HALF_EVEN", Map.of()),
                        new PricingCalculationLineResponse(UUID.randomUUID(), altApiCompId, 2, "API Calls",
                                BuiltInChargeTypes.GRADUATED_TIER, metricApiId, "API_CALLS", aggApiId, 1L,
                                new BigDecimal("25000.000000"), new BigDecimal("5000.000000"), new BigDecimal("5000.000000"), new BigDecimal("20000.000000"),
                                null, null, null, null,
                                List.of(new TierAllocationTrace(0, BigDecimal.ZERO, new BigDecimal("20000"), new BigDecimal("0.0015"), null, new BigDecimal("20000"), new BigDecimal("30.0000"), true)),
                                null, BigDecimal.ZERO, new BigDecimal("30.0000"), new BigDecimal("30.0000"), CurrencyCode.USD, "HALF_EVEN", Map.of()),
                        new PricingCalculationLineResponse(UUID.randomUUID(), altTokCompId, 3, "AI Tokens Package",
                                BuiltInChargeTypes.PACKAGE, metricTokenId, "AI_TOKENS", aggTokenId, 1L,
                                new BigDecimal("100000.000000"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100000.000000"),
                                null, new BigDecimal("50000"), PackageRoundingPolicy.CEILING, new BigDecimal("2"),
                                List.of(), null, BigDecimal.ZERO, new BigDecimal("20.0000"), new BigDecimal("20.0000"), CurrencyCode.USD, "HALF_EVEN", Map.of())
                )
        );
        when(pricingEngineApi.evaluateDryRun(eq(orgId), any(), eq(false))).thenReturn(simTrace);
        when(taxEstimationApi.estimateTax(eq(orgId), any(), eq(CurrencyCode.USD), any())).thenReturn(
                new TaxEstimateResponse(true, CurrencyCode.USD, pEnd, new BigDecimal("140.0000"),
                        new BigDecimal("21.0000"), new BigDecimal("161.0000"),
                        List.of(new EstimatedTaxLineResponse(UUID.randomUUID(), "VAT15", "VAT", TaxType.VAT,
                                new BigDecimal("15.0000"), TaxCalculationMode.EXCLUSIVE, TaxCategoryScope.ALL,
                                new BigDecimal("140.0000"), new BigDecimal("21.0000"))),
                        "Tax calculated")
        );

        var res = simulationService.createSimulation(orgId.toString(), new CreatePricingSimulationRequest(
                customerId, subId, periodId, invoiceId, altPlanId, altVerId,
                null, null, null, true, "Compare Growth tier pricing"
        ), "127.0.0.1");

        assertThat(res.status()).isEqualTo(SimulationStatus.COMPLETED);
        assertThat(res.comparisonBasis()).isEqualTo(SimulationComparisonBasis.TAX_INCLUSIVE_COMPARABLE);
        assertThat(res.taxComparable()).isTrue();
        assertThat(res.originalComparableSubtotal()).isEqualByComparingTo("150.0000");
        assertThat(res.originalTaxAmount()).isEqualByComparingTo("22.5000");
        assertThat(res.simulatedComparableSubtotal()).isEqualByComparingTo("140.0000");
        assertThat(res.simulatedTaxAmount()).isEqualByComparingTo("21.0000");
        assertThat(res.simulatedTotalComparable()).isEqualByComparingTo("161.0000");
        // Difference = (161.0000 - 172.5000) = -11.5000 (-6.6667%)
        assertThat(res.differenceAmount()).isEqualByComparingTo("-11.5000");
        assertThat(res.differencePercentage()).isEqualByComparingTo("-6.6667");
        assertThat(res.revisionDriftDetected()).isFalse();
        assertThat(res.lines()).hasSize(3);
        assertThat(res.lines().stream().filter(l -> "AI_TOKENS".equals(l.metricCode())).findFirst().orElseThrow().explanationReason())
                .contains("introduced in alternative plan");

        // Verify strictly read-only wrt mutation APIs
        verify(aggregationQueryApi, never()).recomputeWindow(any(), any(), any(), any());
        verify(pricingEngineApi, never()).calculateAndRecord(any(), any(), any());
    }

    @Test
    void excludesProrationAndFlagsRevisionDriftAndSupportsImmutableRerun() {
        // Invoice has $30 proration adjustment AND usage agg rev changed from 1 -> 3
        InvoiceTraceResponse origTrace = buildSampleInvoiceTrace(
                InvoiceStatus.FINALIZED,
                new BigDecimal("50.0000"),
                new BigDecimal("100.0000"),
                new BigDecimal("30.0000"),
                new BigDecimal("19.5000"),
                TaxCalculationMode.EXCLUSIVE,
                1L
        );
        PricingPlanVersionResponse altPlanVer = buildGrowthPlanVersion(PricingPlanVersionStatus.ARCHIVED, CurrencyCode.USD);
        UsageAggregationResponse apiAgg = new UsageAggregationResponse(
                aggApiId, orgId, customerId, metricApiId, "API_CALLS", AggregationType.COUNT,
                WindowGranularity.MONTHLY, pStart, pEnd, new BigDecimal("28000.000000"),
                null, null, 28000L, 3L, 3L, pStart, pEnd, pEnd, UUID.randomUUID(), pEnd);
        UsageAggregationResponse tokenAgg = new UsageAggregationResponse(
                aggTokenId, orgId, customerId, metricTokenId, "AI_TOKENS", AggregationType.SUM,
                WindowGranularity.MONTHLY, pStart, pEnd, new BigDecimal("100000.000000"),
                null, null, 100L, 1L, 1L, pStart, pEnd, pEnd, UUID.randomUUID(), pEnd);

        when(invoiceQueryApi.findInvoiceTrace(orgId, invoiceId)).thenReturn(Optional.of(origTrace));
        when(planCatalogueQueryApi.findPlanVersion(orgId, origVerId)).thenReturn(Optional.of(buildStarterPlanVersion()));
        when(planCatalogueQueryApi.findPlanVersion(orgId, altVerId)).thenReturn(Optional.of(altPlanVer));
        when(metricCatalogueApi.findByOrganizationAndId(orgId, metricApiId)).thenReturn(Optional.of(metricDto(metricApiId, "API_CALLS", "API Calls")));
        when(metricCatalogueApi.findByOrganizationAndId(orgId, metricTokenId)).thenReturn(Optional.of(metricDto(metricTokenId, "AI_TOKENS", "AI Tokens")));
        when(aggregationQueryApi.findAggregation(orgId, customerId, metricApiId, WindowGranularity.MONTHLY, pStart, pEnd))
                .thenReturn(Optional.of(apiAgg));
        when(aggregationQueryApi.findAggregation(orgId, customerId, metricTokenId, WindowGranularity.MONTHLY, pStart, pEnd))
                .thenReturn(Optional.of(tokenAgg));

        UUID altFlatCompId = altPlanVer.components().get(0).id();
        when(pricingEngineApi.evaluateDryRun(eq(orgId), any(), eq(false))).thenReturn(
                new PricingCalculationTraceResponse(
                        UUID.randomUUID(), orgId, customerId, altPlanId, altVerId, "GROWTH", "Growth Plan", 1,
                        CurrencyCode.USD, WindowGranularity.MONTHLY, pStart, pEnd,
                        new BigDecimal("180.0000"), BigDecimal.ZERO, BigDecimal.ZERO,
                        new BigDecimal("180.0000"), new BigDecimal("180.0000"), "HALF_EVEN", now, Map.of(),
                        List.of(new PricingCalculationLineResponse(UUID.randomUUID(), altFlatCompId, 1, "Platform Base Fee",
                                BuiltInChargeTypes.FLAT_FEE, null, null, null, null,
                                BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE,
                                new BigDecimal("180.0000"), null, null, null, List.of(), null, BigDecimal.ZERO,
                                new BigDecimal("180.0000"), new BigDecimal("180.0000"), CurrencyCode.USD, "HALF_EVEN", Map.of()))
                )
        );

        var firstSim = simulationService.createSimulation(orgId.toString(), new CreatePricingSimulationRequest(
                null, null, null, invoiceId, altPlanId, altVerId, null, null, null, true, "Baseline check"
        ), "127.0.0.1");

        // Normalized to PRE_TAX because original invoice had proration excluded ($30.0000)
        assertThat(firstSim.comparisonBasis()).isEqualTo(SimulationComparisonBasis.PRE_TAX_PRICING_ENGINE_EQUIVALENT);
        assertThat(firstSim.taxComparable()).isFalse();
        assertThat(firstSim.originalProrationExcluded()).isEqualByComparingTo("30.0000");
        assertThat(firstSim.originalComparableSubtotal()).isEqualByComparingTo("150.0000");
        assertThat(firstSim.simulatedTotalComparable()).isEqualByComparingTo("180.0000");
        assertThat(firstSim.differenceAmount()).isEqualByComparingTo("30.0000");
        assertThat(firstSim.differencePercentage()).isEqualByComparingTo("20.0000");
        assertThat(firstSim.revisionDriftDetected()).isTrue();

        ArgumentCaptor<PricingSimulationEntity> simCaptor = ArgumentCaptor.forClass(PricingSimulationEntity.class);
        verify(simulationRepository).save(simCaptor.capture());
        PricingSimulationEntity persistedFirst = simCaptor.getValue();

        when(simulationRepository.findByIdAndOrganizationId(firstSim.id(), orgId))
                .thenReturn(Optional.of(persistedFirst));

        var rerun = simulationService.rerunSimulation(orgId.toString(), firstSim.id(), "Re-verify after late events", "127.0.0.1");
        assertThat(rerun.id()).isNotEqualTo(firstSim.id());
        assertThat(rerun.parentSimulationId()).isEqualTo(firstSim.id());
        assertThat(rerun.notes()).isEqualTo("Re-verify after late events");
    }

    @Test
    void enforcesRejectionsForDraftNonFinalizedInvoiceCurrencyMismatchAndMissingHistoricalAggregation() {
        // 1. Draft candidate plan version rejected
        PricingPlanVersionResponse draftAlt = buildGrowthPlanVersion(PricingPlanVersionStatus.DRAFT, CurrencyCode.USD);
        when(planCatalogueQueryApi.findPlanVersion(orgId, altVerId)).thenReturn(Optional.of(draftAlt));

        assertThatThrownBy(() -> simulationService.createSimulation(orgId.toString(),
                new CreatePricingSimulationRequest(customerId, subId, periodId, invoiceId, altPlanId, altVerId,
                        null, null, null, true, null), "127.0.0.1"))
                .isInstanceOf(SimulationException.class)
                .extracting(e -> ((SimulationException) e).getErrorCode())
                .isEqualTo(SimulationErrorCode.CANDIDATE_VERSION_NOT_IMMUTABLE);

        // 2. Non-finalized baseline invoice rejected (409)
        PricingPlanVersionResponse publishedBdt = buildGrowthPlanVersion(PricingPlanVersionStatus.PUBLISHED, CurrencyCode.BDT);
        when(planCatalogueQueryApi.findPlanVersion(orgId, altVerId)).thenReturn(Optional.of(publishedBdt));
        when(invoiceQueryApi.findInvoiceTrace(orgId, invoiceId)).thenReturn(Optional.of(buildSampleInvoiceTrace(
                InvoiceStatus.DRAFT, new BigDecimal("50"), new BigDecimal("100"), BigDecimal.ZERO, BigDecimal.ZERO,
                TaxCalculationMode.EXCLUSIVE, 1L)));

        assertThatThrownBy(() -> simulationService.createSimulation(orgId.toString(),
                new CreatePricingSimulationRequest(null, null, null, invoiceId, null, altVerId,
                        null, null, null, true, null), "127.0.0.1"))
                .isInstanceOf(SimulationException.class)
                .extracting(e -> ((SimulationException) e).getErrorCode())
                .isEqualTo(SimulationErrorCode.INVOICE_NOT_FINALIZED);

        // 3. Currency mismatch (USD invoice vs BDT candidate plan) rejected (422)
        when(invoiceQueryApi.findInvoiceTrace(orgId, invoiceId)).thenReturn(Optional.of(buildSampleInvoiceTrace(
                InvoiceStatus.FINALIZED, new BigDecimal("50"), new BigDecimal("100"), BigDecimal.ZERO, BigDecimal.ZERO,
                TaxCalculationMode.EXCLUSIVE, 1L)));
        assertThatThrownBy(() -> simulationService.createSimulation(orgId.toString(),
                new CreatePricingSimulationRequest(null, null, null, invoiceId, null, altVerId,
                        null, null, null, true, null), "127.0.0.1"))
                .isInstanceOf(SimulationException.class)
                .extracting(e -> ((SimulationException) e).getErrorCode())
                .isEqualTo(SimulationErrorCode.CURRENCY_MISMATCH);

        // 4. Missing Phase 4 historical aggregation for new metric fails cleanly (never calls recomputeWindow!)
        PricingPlanVersionResponse publishedUsd = buildGrowthPlanVersion(PricingPlanVersionStatus.PUBLISHED, CurrencyCode.USD);
        when(planCatalogueQueryApi.findPlanVersion(orgId, altVerId)).thenReturn(Optional.of(publishedUsd));
        when(metricCatalogueApi.findByOrganizationAndId(orgId, metricApiId)).thenReturn(Optional.of(metricDto(metricApiId, "API_CALLS", "API Calls")));
        when(aggregationQueryApi.findAggregation(orgId, customerId, metricApiId, WindowGranularity.MONTHLY, pStart, pEnd))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> simulationService.createSimulation(orgId.toString(),
                new CreatePricingSimulationRequest(null, null, null, invoiceId, null, altVerId,
                        null, null, null, true, null), "127.0.0.1"))
                .isInstanceOf(SimulationException.class)
                .extracting(e -> ((SimulationException) e).getErrorCode())
                .isEqualTo(SimulationErrorCode.MISSING_HISTORICAL_AGGREGATION);

        verify(aggregationQueryApi, never()).recomputeWindow(any(), any(), any(), any());
    }

    @Test
    void handlesZeroBaselinePercentageSafely() {
        var deltaZeroToZero = calculator.computeDelta(Money.zero(CurrencyCode.USD), Money.zero(CurrencyCode.USD));
        assertThat(deltaZeroToZero.differenceAmount().amount()).isEqualByComparingTo("0.0000");
        assertThat(deltaZeroToZero.differencePercentage()).isEqualByComparingTo("0.0000");

        var deltaZeroToPositive = calculator.computeDelta(Money.zero(CurrencyCode.USD), Money.of("25.00", CurrencyCode.USD));
        assertThat(deltaZeroToPositive.differenceAmount().amount()).isEqualByComparingTo("25.0000");
        assertThat(deltaZeroToPositive.differencePercentage()).isNull();
    }

    private InvoiceTraceResponse buildSampleInvoiceTrace(
            InvoiceStatus status,
            BigDecimal flatAmt,
            BigDecimal usageAmt,
            BigDecimal prorationAmt,
            BigDecimal taxAmt,
            TaxCalculationMode taxMode,
            long apiAggRev
    ) {
        BigDecimal subtotal = flatAmt.add(usageAmt).add(prorationAmt);
        BigDecimal grandTotal = subtotal.add(taxAmt);
        InvoiceResponse inv = new InvoiceResponse(
                invoiceId, "INV-2026-0001", orgId, customerId, subId, periodId, UUID.randomUUID(),
                origPlanId, origVerId, UUID.randomUUID(), CurrencyCode.USD, status,
                pStart, pEnd, pEnd, pEnd.plusSeconds(86400 * 14L),
                subtotal, BigDecimal.ZERO, taxAmt, grandTotal, "HALF_EVEN",
                status == InvoiceStatus.FINALIZED ? pEnd : null, 1L, pEnd, pEnd
        );
        UUID origFlatLineId = UUID.randomUUID();
        UUID origApiLineId = UUID.randomUUID();
        List<InvoiceLineResponse> lines = new java.util.ArrayList<>(List.of(
                new InvoiceLineResponse(UUID.randomUUID(), invoiceId, 1, InvoiceLineType.RECURRING_FEE,
                        "Platform Base Fee", null, null, null, origVerId, inv.pricingCalculationId(), origFlatLineId,
                        null, null, null, BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ONE, flatAmt, flatAmt,
                        true, BigDecimal.ZERO, flatAmt, CurrencyCode.USD, Map.of()),
                new InvoiceLineResponse(UUID.randomUUID(), invoiceId, 2, InvoiceLineType.USAGE_CHARGE,
                        "API Calls", metricApiId, "API_CALLS", null, origVerId, inv.pricingCalculationId(), origApiLineId,
                        aggApiId, apiAggRev, null, new BigDecimal("25000"), BigDecimal.ZERO, new BigDecimal("25000"),
                        new BigDecimal("0.0040"), usageAmt, true, BigDecimal.ZERO, usageAmt, CurrencyCode.USD, Map.of())
        ));
        if (prorationAmt.compareTo(BigDecimal.ZERO) != 0) {
            lines.add(new InvoiceLineResponse(UUID.randomUUID(), invoiceId, 3, InvoiceLineType.PRORATION_ADJUSTMENT,
                    "Mid-cycle Upgrade Proration", null, null, null, origVerId, null, null,
                    null, null, UUID.randomUUID(), BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ONE, prorationAmt, prorationAmt,
                    true, BigDecimal.ZERO, prorationAmt, CurrencyCode.USD, Map.of()));
        }
        List<InvoiceTaxLineResponse> taxLines = taxAmt.compareTo(BigDecimal.ZERO) > 0
                ? List.of(new InvoiceTaxLineResponse(UUID.randomUUID(), UUID.randomUUID(), "VAT15", "VAT", TaxType.VAT,
                new BigDecimal("15.0000"), taxMode, TaxCategoryScope.ALL, subtotal, taxAmt, CurrencyCode.USD, pEnd))
                : List.of();
        PricingCalculationTraceResponse calcTrace = new PricingCalculationTraceResponse(
                inv.pricingCalculationId(), orgId, customerId, origPlanId, origVerId, "STARTER", "Starter Plan", 1,
                CurrencyCode.USD, WindowGranularity.MONTHLY, pStart, pEnd,
                flatAmt.add(usageAmt), BigDecimal.ZERO, BigDecimal.ZERO, flatAmt.add(usageAmt), flatAmt.add(usageAmt),
                "HALF_EVEN", pEnd, Map.of(),
                List.of(
                        new PricingCalculationLineResponse(origFlatLineId, null, 1, "Platform Base Fee", BuiltInChargeTypes.FLAT_FEE,
                                null, null, null, null, BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE,
                                flatAmt, null, null, null, List.of(), null, BigDecimal.ZERO, flatAmt, flatAmt, CurrencyCode.USD, "HALF_EVEN", Map.of()),
                        new PricingCalculationLineResponse(origApiLineId, null, 2, "API Calls", BuiltInChargeTypes.PER_UNIT,
                                metricApiId, "API_CALLS", aggApiId, apiAggRev, new BigDecimal("25000"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("25000"),
                                new BigDecimal("0.0040"), null, null, null, List.of(), null, BigDecimal.ZERO, usageAmt, usageAmt, CurrencyCode.USD, "HALF_EVEN", Map.of())
                )
        );
        return new InvoiceTraceResponse(inv, lines, taxLines, calcTrace, Map.of());
    }

    private PricingPlanVersionResponse buildStarterPlanVersion() {
        return new PricingPlanVersionResponse(
                origVerId, origPlanId, orgId, "STARTER", "Starter Plan", 1, PricingPlanVersionStatus.PUBLISHED,
                BillingCycle.MONTHLY, CurrencyCode.USD, pStart, pStart, null, null,
                List.of(
                        new PricingComponentResponse(UUID.randomUUID(), 1, "Platform Base Fee", null, BuiltInChargeTypes.FLAT_FEE,
                                null, null, true, true,
                                new ChargeConfigurationSpec(CurrencyCode.USD, new BigDecimal("50.0000"), null, null, null, null, null, false, Map.of()),
                                List.of(), null, null),
                        new PricingComponentResponse(UUID.randomUUID(), 2, "API Calls", null, BuiltInChargeTypes.PER_UNIT,
                                metricApiId, "API_CALLS", false, true,
                                new ChargeConfigurationSpec(CurrencyCode.USD, null, new BigDecimal("0.0040"), null, null, null, null, false, Map.of()),
                                List.of(), null, null)
                )
        );
    }

    private PricingPlanVersionResponse buildGrowthPlanVersion(PricingPlanVersionStatus status, CurrencyCode currency) {
        return new PricingPlanVersionResponse(
                altVerId, altPlanId, orgId, "GROWTH", "Growth Plan", 1, status,
                BillingCycle.MONTHLY, currency, pStart, pStart, null,
                new MinimumCommitmentSpec(MinimumCommitmentScope.PLAN_LEVEL, new BigDecimal("90.0000"), currency),
                List.of(
                        new PricingComponentResponse(UUID.randomUUID(), 1, "Platform Base Fee", null, BuiltInChargeTypes.FLAT_FEE,
                                null, null, true, true,
                                new ChargeConfigurationSpec(currency, new BigDecimal("90.0000"), null, null, null, null, null, false, Map.of()),
                                List.of(), null, null),
                        new PricingComponentResponse(UUID.randomUUID(), 2, "API Calls", null, BuiltInChargeTypes.GRADUATED_TIER,
                                metricApiId, "API_CALLS", false, true,
                                new ChargeConfigurationSpec(currency, null, null, null, null, null, null, false, Map.of()),
                                List.of(new TierSpec(0, BigDecimal.ZERO, new BigDecimal("20000"), new BigDecimal("0.0015"), null)),
                                new FreeAllowanceSpec(new BigDecimal("5000"), WindowGranularity.MONTHLY, false), null),
                        new PricingComponentResponse(UUID.randomUUID(), 3, "AI Tokens Package", null, BuiltInChargeTypes.PACKAGE,
                                metricTokenId, "AI_TOKENS", false, true,
                                new ChargeConfigurationSpec(currency, null, null, new BigDecimal("50000"), new BigDecimal("10.0000"),
                                        PackageRoundingPolicy.CEILING, null, false, Map.of()),
                                List.of(), null, null)
                )
        );
    }

    private MetricResponse metricDto(UUID id, String code, String name) {
        return new MetricResponse(id, orgId, code, code, name, null, "units", AggregationType.SUM,
                null, null, MetricStatus.ACTIVE, true, List.of(), Map.of(), 1L, pStart, pStart);
    }
}
